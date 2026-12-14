package br.com.vanep.contractdocument.listener;

import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.exception.ContractDocumentRenderException;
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
public class ContractDocumentFailureListener {

  private static final Logger log = LoggerFactory.getLogger(ContractDocumentFailureListener.class);

  // Single conditional UPDATE: never locks a document that is already FAILED (avoiding AB-BA
  // deadlocks with concurrent admin retries that lock contract_document before failed_jobs).
  private static final String MARK_FAILED_SQL =
      """
      UPDATE contract_document
      SET status = 'FAILED', failure_code = ?, failed_at = ?, updated_at = GREATEST(updated_at, ?)
      WHERE contract_id IN (SELECT id FROM contract WHERE token = ?)
        AND status = 'PENDING'
      """;

  private final EntityManager entityManager;
  private final Clock clock;

  public ContractDocumentFailureListener(EntityManager entityManager, Clock clock) {
    this.entityManager = entityManager;
    this.clock = clock;
  }

  // Runs inside JobService.moveToFailedJobs's transaction so failed_jobs and FAILED commit
  // together.
  @EventListener
  public void onJobGaveUp(JobEvent.GaveUp event) {
    if (!JobType.GENERATE_CONTRACT_PDF.name().equals(event.type())) {
      return;
    }
    try {
      Object rawToken = event.payload() == null ? null : event.payload().get("contractToken");
      if (!(rawToken instanceof String contractToken) || contractToken.isBlank()) {
        log.error("contract_document_failed job={} missing contractToken", event.token());
        return;
      }
      ContractDocumentFailureCode code = ContractDocumentRenderException.codeOf(event.failure());
      Instant failedAt = clock.instant();
      entityManager.flush();
      int updated =
          SavepointSqlExecutor.run(
              entityManager,
              "contract_doc_fail",
              "contract " + contractToken,
              connection -> executeMarkFailed(connection, contractToken, code, failedAt));
      if (updated > 0) {
        // TODO(VAN-126): replace log-only signal with automated alert once observability (VAN-85)
        // is available.
        log.error("contract_document_failed contract={} code={}", contractToken, code);
      }
    } catch (RuntimeException unexpected) {
      log.error("Could not mark contract document FAILED for job {}", event.token(), unexpected);
    }
  }

  public int executeMarkFailed(
      Connection connection,
      String contractToken,
      ContractDocumentFailureCode code,
      Instant failedAt)
      throws SQLException {
    try (PreparedStatement update = connection.prepareStatement(MARK_FAILED_SQL)) {
      update.setString(1, code.name());
      update.setTimestamp(2, Timestamp.from(failedAt));
      update.setTimestamp(3, Timestamp.from(failedAt));
      update.setString(4, contractToken);
      return update.executeUpdate();
    }
  }
}
