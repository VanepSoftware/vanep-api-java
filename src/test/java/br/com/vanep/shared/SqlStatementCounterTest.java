package br.com.vanep.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.shared.nplusone.NPlusOneDetector;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class SqlStatementCounterTest {

  @Test
  void countsOnlyStatementsExecutedOnTheCallingThread() throws Exception {
    SqlStatementCounter counter = new SqlStatementCounter();
    SqlStatementCounter.Inspector inspector = new SqlStatementCounter.Inspector();
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch finished = new CountDownLatch(1);

    long count =
        counter.countStatements(
            () -> {
              Thread background =
                  new Thread(
                      () -> {
                        started.countDown();
                        inspector.inspect("select 1");
                        inspector.inspect("select 2");
                        inspector.inspect("select 3");
                        finished.countDown();
                      });
              background.start();
              try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
              }
              inspector.inspect("select 42");
            });

    assertThat(count).isEqualTo(1);
  }

  @Test
  void countsStatementsForwardedFromNPlusOneDetector() {
    SqlStatementCounter counter = new SqlStatementCounter();
    NPlusOneDetector detector = new NPlusOneDetector();

    long count =
        counter.countStatements(
            () -> {
              detector.inspect("select 1");
              detector.inspect("select 2");
            });

    assertThat(count).isEqualTo(2);
  }

  @Test
  void clearsThreadStateEvenWhenTheActionThrows() {
    SqlStatementCounter counter = new SqlStatementCounter();
    SqlStatementCounter.Inspector inspector = new SqlStatementCounter.Inspector();

    assertThatThrownBy(
            () ->
                counter.countStatements(
                    () -> {
                      inspector.inspect("select 1");
                      throw new IllegalStateException("boom");
                    }))
        .isInstanceOf(IllegalStateException.class);

    inspector.inspect("select 2");
    assertThat(counter.countStatements(() -> inspector.inspect("select 3"))).isEqualTo(1);
  }
}
