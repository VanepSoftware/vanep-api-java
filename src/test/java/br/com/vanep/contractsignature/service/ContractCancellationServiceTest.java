package br.com.vanep.contractsignature.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractsignature.SignatureFlowTestBase;
import br.com.vanep.job.enums.JobType;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

class ContractCancellationServiceTest extends SignatureFlowTestBase {

  @Autowired private ContractCancellationService cancellations;

  @ParameterizedTest
  @EnumSource(
      value = ContractCancelReason.class,
      mode = EnumSource.Mode.EXCLUDE,
      names = "SLOT_TAKEN")
  void everyDocumentOfASendingWithoutAnAnswerIsFoundAndBlocked(ContractCancelReason reason) {
    printDocument();
    gateway.loseNextCreateAnswer();
    runDueJobs();
    gateway.create(gateway.createdRequests().getFirst());
    assertThat(findProviderId(contractToken)).isNull();

    Instant cancelledAt = Instant.now();
    cancel(reason);

    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT))
        .singleElement()
        .satisfies(job -> assertThat(job.getRunAt()).isAfter(cancelledAt.plusSeconds(29)));
    runDueJobs();
    assertThat(gateway.isCancelled("fake-document-1")).isTrue();
    assertThat(gateway.isCancelled("fake-document-2")).isTrue();
  }

  @Test
  void aRequestedSendingThatCreatedNothingLeavesNothingBehind() {
    printDocument();

    cancel(ContractCancelReason.ADMIN_CANCELLED);
    runDueJobs();

    assertThat(gateway.createdRequests()).isEmpty();
    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).isEmpty();
    assertThat(jdbc.queryForObject("select count(*) from failed_jobs", Long.class)).isZero();
  }

  @Test
  void nothingIsSearchedWhenTheSendingWasNeverRequested() {
    cancel(ContractCancelReason.CLIENT_REFUSED);

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).isEmpty();
  }

  @Test
  void aFinishedOrSlotTakenContractDoesNotEnqueueProviderCancellation() {
    sendContract();
    cancel(ContractCancelReason.SLOT_TAKEN);

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).isEmpty();
  }

  private void cancel(ContractCancelReason reason) {
    ContractRefusalReason refusalReason =
        reason == ContractCancelReason.CLIENT_REFUSED
                || reason == ContractCancelReason.DRIVER_REFUSED
            ? ContractRefusalReason.OTHER
            : null;
    transaction.executeWithoutResult(
        status ->
            cancellations.cancel(
                documents.lockByContractToken(contractToken).orElseThrow(),
                reason,
                refusalReason,
                null));
  }
}
