package br.com.vanep.contractdocument.listener;

import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import org.hibernate.Session;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Runs a conditional SQL update inside a JDBC savepoint so a SQL error rolls back only this write
// and never aborts the outer transaction (such as JobService.moveToFailedJobs).
final class SavepointSqlExecutor {

  private static final Logger log = LoggerFactory.getLogger(SavepointSqlExecutor.class);

  @FunctionalInterface
  interface SqlUpdate {
    int execute(Connection connection) throws SQLException;
  }

  private SavepointSqlExecutor() {}

  static int run(
      EntityManager entityManager, String savepointName, String failureContext, SqlUpdate update) {
    return entityManager
        .unwrap(Session.class)
        .doReturningWork(
            connection -> runInSavepoint(connection, savepointName, failureContext, update));
  }

  static int runInSavepoint(
      Connection connection, String savepointName, String failureContext, SqlUpdate update) {
    Savepoint savepoint = null;
    try {
      savepoint = connection.setSavepoint(savepointName);
      int updated = update.execute(connection);
      releaseQuietly(connection, savepoint);
      return updated;
    } catch (SQLException | RuntimeException failure) {
      rollbackQuietly(connection, savepoint, savepointName);
      log.error("Could not execute savepoint update for {}", failureContext, failure);
      return 0;
    }
  }

  static void releaseQuietly(Connection connection, @Nullable Savepoint savepoint) {
    if (savepoint == null) {
      return;
    }
    try {
      connection.releaseSavepoint(savepoint);
    } catch (SQLException ignored) {
      // H2 does not require explicit release; ignore if unsupported.
    }
  }

  static void rollbackQuietly(
      Connection connection, @Nullable Savepoint savepoint, String savepointName) {
    if (savepoint == null) {
      return;
    }
    try {
      connection.rollback(savepoint);
    } catch (SQLException rollbackFailure) {
      log.error("Could not roll back savepoint {}", savepointName, rollbackFailure);
    }
  }
}
