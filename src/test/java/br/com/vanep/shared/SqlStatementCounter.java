package br.com.vanep.shared;

import jakarta.persistence.EntityManagerFactory;
import java.io.Serial;
import org.hibernate.resource.jdbc.spi.StatementInspector;

public class SqlStatementCounter {

  private static final ThreadLocal<long[]> ACTIVE_COUNT = new ThreadLocal<>();

  public SqlStatementCounter() {}

  public SqlStatementCounter(EntityManagerFactory entityManagerFactory) {}

  public long countStatements(Runnable action) {
    long[] previous = ACTIVE_COUNT.get();
    long[] current = new long[1];
    ACTIVE_COUNT.set(current);
    try {
      action.run();
      return current[0];
    } finally {
      if (previous == null) {
        ACTIVE_COUNT.remove();
      } else {
        previous[0] += current[0];
        ACTIVE_COUNT.set(previous);
      }
    }
  }

  public static void recordStatement() {
    long[] count = ACTIVE_COUNT.get();
    if (count != null) {
      count[0]++;
    }
  }

  // Counts SQL statements prepared on the calling thread only, so @Async listeners
  // executing on other threads in the same Spring test context never skew the count.
  public static final class Inspector implements StatementInspector {

    @Serial private static final long serialVersionUID = 1L;

    @Override
    public String inspect(String sql) {
      SqlStatementCounter.recordStatement();
      return sql;
    }
  }
}
