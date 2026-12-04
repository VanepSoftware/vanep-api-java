package br.com.vanep.contractsignature.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractsignature.SignatureFlowTestBase;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.signature.enums.SignedFileKind;
import br.com.vanep.signature.exception.SignatureProviderException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

@RecordApplicationEvents
class SignatureSweepServiceTest extends SignatureFlowTestBase {

  private static final Duration DEADLINE = Duration.ofHours(48);
  private static final Duration RECONCILE_AFTER = Duration.ofHours(6);
  private static final int LIMIT = 5;

  @Autowired private SignatureSweepService sweep;
  @Autowired private ApplicationEvents applicationEvents;

  private final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

  @Test
  void theClientHas48HoursFromTheSending() {
    sendContract();
    sentAgo(DEADLINE.minusMinutes(1));
    sweep.sweepAwaiting(now, LIMIT);
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);

    sentAgo(DEADLINE.plusMinutes(1));
    assertThat(sweep.sweepAwaiting(now, LIMIT)).isEqualTo(1);

    assertExpired(contractToken);
    assertThat(applicationEvents.stream(ContractSignatureEvent.class))
        .containsExactly(
            new ContractSignatureEvent.Cancelled(
                contractToken, ContractCancelReason.SIGNATURE_EXPIRED, null));
    runDueJobs();
    assertThat(gateway.isCancelled(findProviderId(contractToken))).isTrue();
  }

  @Test
  void theDriverHas48HoursFromTheClientsSignature() {
    sendContract();
    sentAgo(DEADLINE.plusHours(40));
    signAsClient(now.minus(DEADLINE).plusSeconds(60));

    sweep.sweepAwaiting(now, LIMIT);
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);

    sweep.sweepAwaiting(now.plusSeconds(120), LIMIT);
    assertExpired(contractToken);
  }

  @Test
  void aSignatureTheWebhookMissedIsNeverCancelled() {
    sendContract();
    sentAgo(DEADLINE.plusMinutes(1));
    signAsClient(now.minus(Duration.ofHours(3)));
    signAsDriver(now.minus(Duration.ofHours(2)));

    assertThat(sweep.sweepAwaiting(now, LIMIT)).isZero();
    runDueJobs();

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
  }

  // A signed contract always has its files, so this one waits for them.
  @Test
  void aFileThatNeverComesKeepsBothSignaturesAndIsTriedAgain() {
    Instant clientSignedAt = now.minus(Duration.ofHours(3));
    Instant driverSignedAt = now.minus(Duration.ofHours(2));
    sendContract();
    sentAgo(DEADLINE.plusMinutes(1));
    signAsClient(clientSignedAt);
    signAsDriver(driverSignedAt);
    gateway.withholdFile(SignedFileKind.PADES);

    sweep.sweepAwaiting(now, LIMIT);
    runJobsUntilGone(JobType.RECONCILE_CONTRACT_SIGNATURE);

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(findDocument().getSignatureClientSignedAt()).isEqualTo(clientSignedAt);
    assertThat(findDocument().getSignatureDriverSignedAt()).isEqualTo(driverSignedAt);

    gateway.withholdFile(null);
    sweep.sweepAwaiting(now.plus(RECONCILE_AFTER).plusSeconds(60), LIMIT);
    runDueJobs();
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
  }

  @Test
  void anOverdueContractIsKeptUntilTheProviderAnswers() {
    sendContract();
    sentAgo(DEADLINE.plusMinutes(1));
    gateway.failWith(SignatureProviderException.ofTransient("Down", null));

    assertThat(sweep.sweepAwaiting(now, LIMIT)).isZero();
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(findDocument().getSignatureLastReconciledAt()).isEqualTo(now);

    gateway.recover();
    sweep.sweepAwaiting(now.plusSeconds(60), LIMIT);
    assertExpired(contractToken);
  }

  // A wrong key would make every document look deleted, so only an admin cancels these.
  @Test
  void anOverdueContractWhoseProviderDocumentIsGoneIsNotCancelled() {
    sendContract();
    sentAgo(DEADLINE.plusMinutes(1));
    gateway.delete(findProviderId(contractToken));

    assertThat(sweep.sweepAwaiting(now, LIMIT)).isZero();
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
  }

  @Test
  void anOverdueContractWhoseProviderDocumentIsGoneIsReadOncePerInterval() {
    sendContract();
    String providerId = findProviderId(contractToken);
    sentAgo(DEADLINE.plusMinutes(1));
    gateway.delete(providerId);

    sweep.sweepAwaiting(now, LIMIT);
    sweep.sweepAwaiting(now.plusSeconds(60), LIMIT);
    assertThat(gateway.reads()).containsExactly(providerId);

    // An outage is no answer, so the next round tries again and finds the document back.
    Instant nextRead = now.plus(RECONCILE_AFTER).plusSeconds(60);
    gateway.failWith(SignatureProviderException.ofTransient("Down", null));
    sweep.sweepAwaiting(nextRead, LIMIT);
    gateway.recover();
    gateway.restore(providerId);
    sweep.sweepAwaiting(nextRead.plusSeconds(60), LIMIT);
    assertExpired(contractToken);
  }

  @Test
  void aContractNotSentYetHasNoDeadline() {
    printDocument();

    assertThat(sweep.sweepAwaiting(now.plus(DEADLINE.multipliedBy(10)), LIMIT)).isZero();
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
  }

  @Test
  void aContractWithoutNewsIsReadOncePerInterval() {
    sendContract();
    sentAgo(RECONCILE_AFTER.plusMinutes(1));
    signAsClient(now.minus(Duration.ofHours(2)));

    sweep.sweepAwaiting(now, LIMIT);
    sweep.sweepAwaiting(now.plusSeconds(60), LIMIT);

    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE)).hasSize(1);
    runDueJobs();
    assertThat(findDocument().getSignatureClientSignedAt()).isNotNull();
  }

  @Test
  void eachRoundReadsOnlyTheLimitOldestNewsFirst() {
    String second = acceptContractOf(createClient("Bruno Lima", "bruno@vanep.com", "12345678909"));
    String third = acceptContractOf(createClient("Clara Dias", "clara@vanep.com", "98765432100"));
    sendContract();
    sentAgo(contractToken, DEADLINE.plusMinutes(1));
    sentAgo(second, DEADLINE.plusMinutes(3));
    sentAgo(third, RECONCILE_AFTER.plusMinutes(1));

    sweep.sweepAwaiting(now, 1);
    assertExpired(second);
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);

    sweep.sweepAwaiting(now, 2);
    assertExpired(contractToken);
    assertThat(findDocument(third).getSignatureLastReconciledAt()).isEqualTo(now);
  }

  @Test
  void aContractTheProviderCannotReadGoesBehindTheOthers() {
    String second = acceptContractOf(createClient("Bruno Lima", "bruno@vanep.com", "12345678909"));
    sendContract();
    sentAgo(contractToken, DEADLINE.plusMinutes(3));
    sentAgo(second, DEADLINE.plusMinutes(1));
    gateway.stopAnsweringFor(findProviderId(contractToken));

    sweep.sweepAwaiting(now, 1);
    sweep.sweepAwaiting(now.plusSeconds(60), 1);
    assertExpired(second);

    sweep.sweepAwaiting(now.plusSeconds(120), 1);
    assertThat(gateway.reads())
        .containsExactly(
            findProviderId(contractToken), findProviderId(second), findProviderId(contractToken));
  }

  private void assertExpired(String token) {
    assertThat(findStatus(token)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findDocument(token).getCancelReason())
        .isEqualTo(ContractCancelReason.SIGNATURE_EXPIRED);
  }

  private void sentAgo(Duration elapsed) {
    sentAgo(contractToken, elapsed);
  }

  private void sentAgo(String token, Duration elapsed) {
    jdbc.update(
        "update contract_document set signature_sent_at = ?, signature_last_reconciled_at = null"
            + " where id = ?",
        now.minus(elapsed).atOffset(ZoneOffset.UTC),
        findDocument(token).getId());
  }
}
