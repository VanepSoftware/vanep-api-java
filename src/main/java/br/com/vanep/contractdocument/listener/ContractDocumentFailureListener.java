package br.com.vanep.contractdocument.listener;

import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.exception.ContractDocumentRenderException;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.event.JobEvent;
import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import org.hibernate.Session;
import org.jspecify.annotations.Nullable;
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
      SET status = 'FAILED', failure_code = ?, failed_at = ?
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
  // together. Uses a JDBC savepoint directly instead of a @Transactional repository proxy so a
  // SQL error rolls back only this update and never aborts the outer transaction.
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
      int updated = markFailedInSavepoint(contractToken, code, failedAt);
      if (updated > 0) {
        // TODO(VAN-126): replace log-only signal with automated alert once observability (VAN-85)
        // is available.
        log.error("contract_document_failed contract={} code={}", contractToken, code);
      }
    } catch (RuntimeException unexpected) {
      log.error("Could not mark contract document FAILED for job {}", event.token(), unexpected);
    }
  }

  int markFailedInSavepoint(
      String contractToken, ContractDocumentFailureCode code, Instant failedAt) {
    return entityManager
        .unwrap(Session.class)
        .doReturningWork(
            connection -> updateWithSavepoint(connection, contractToken, code, failedAt));
  }

  int updateWithSavepoint(
      Connection connection,
      String contractToken,
      ContractDocumentFailureCode code,
      Instant failedAt) {
    Savepoint savepoint = null;
    try {
      savepoint = connection.setSavepoint("contract_doc_fail");
      int updated = executeMarkFailed(connection, contractToken, code, failedAt);
      releaseQuietly(connection, savepoint);
      return updated;
    } catch (SQLException | RuntimeException failure) {
      rollbackQuietly(connection, savepoint);
      log.error("Could not mark contract document FAILED for contract {}", contractToken, failure);
      return 0;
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
      update.setString(3, contractToken);
      return update.executeUpdate();
    }
  }

  static void releaseQuietly(Connection connection, Savepoint savepoint) {
    if (savepoint == null) {
      return;
    }
    try {
      connection.releaseSavepoint(savepoint);
    } catch (SQLException ignored) {
      // H2 does not require explicit release; ignore if unsupported.
    }
  }

  static void rollbackQuietly(Connection connection, @Nullable Savepoint savepoint) {
    if (savepoint == null) {
      return;
    }
    try {
      connection.rollback(savepoint);
    } catch (SQLException rollbackFailure) {
      log.error("Could not roll back contract_document savepoint", rollbackFailure);
    }
  }
}
