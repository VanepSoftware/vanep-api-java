package br.com.vanep.contractdocument.listener;

import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contractdocument.exception.ContractSignatureSendException;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.event.JobEvent;
import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class ContractSignatureSendFailureListener {

  private static final Logger log =
      LoggerFactory.getLogger(ContractSignatureSendFailureListener.class);

  // Single conditional UPDATE matching the current send job token: never overwrites a sent
  // document or a newer retry, and avoids AB-BA deadlocks with admin retries.
  private static final String MARK_SEND_FAILED_SQL =
      """
      UPDATE contract_document
      SET signature_send_failure_code = ?, signature_send_failed_at = ?, updated_at = GREATEST(updated_at, ?)
      WHERE contract_id IN (SELECT id FROM contract WHERE token = ?)
        AND signature_provider_document_id IS NULL
        AND signature_send_job_token = ?
      """;

  private final EntityManager entityManager;
  private final Clock clock;

  public ContractSignatureSendFailureListener(EntityManager entityManager, Clock clock) {
    this.entityManager = entityManager;
    this.clock = clock;
  }

  // Runs inside JobService.moveToFailedJobs's transaction so failed_jobs and the document failure
  // markers commit together.
  @EventListener
  public void onJobGaveUp(JobEvent.GaveUp event) {
    if (!JobType.SEND_CONTRACT_FOR_SIGNATURE.name().equals(event.type())) {
      return;
    }
    try {
      Object rawToken = event.payload() == null ? null : event.payload().get("contractToken");
      if (!(rawToken instanceof String contractToken) || contractToken.isBlank()) {
        log.error("contract_signature_send_failed job={} missing contractToken", event.token());
        return;
      }
      SignatureSendFailureCode code = ContractSignatureSendException.codeOf(event.failure());
      Instant failedAt = clock.instant();
      entityManager.flush();
      int updated =
          SavepointSqlExecutor.run(
              entityManager,
              "contract_sig_send_fail",
              "contract " + contractToken,
              connection ->
                  executeMarkSendFailed(connection, contractToken, event.token(), code, failedAt));
      String reason = event.failure() == null ? null : event.failure().getMessage();
      log.error(
          "contract_signature_send_failed contract={} code={} permanent={} updated={} reason={}",
          contractToken,
          code,
          event.permanent(),
          updated,
          reason);
    } catch (RuntimeException unexpected) {
      log.error("Could not mark signature send failed for job {}", event.token(), unexpected);
    }
  }

  public int executeMarkSendFailed(
      Connection connection,
      String contractToken,
      String jobToken,
      SignatureSendFailureCode code,
      Instant failedAt)
      throws SQLException {
    try (PreparedStatement update = connection.prepareStatement(MARK_SEND_FAILED_SQL)) {
      update.setString(1, code.name());
      update.setTimestamp(2, Timestamp.from(failedAt));
      update.setTimestamp(3, Timestamp.from(failedAt));
      update.setString(4, contractToken);
      update.setString(5, jobToken);
      return update.executeUpdate();
    }
  }
}
