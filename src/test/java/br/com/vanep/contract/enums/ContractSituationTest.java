package br.com.vanep.contract.enums;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ContractSituationTest {

  private static final Instant T0 = Instant.parse("2027-01-11T12:00:00Z");

  @ParameterizedTest
  @EnumSource(
      value = ContractStatus.class,
      names = {"SIGNED", "ACTIVE", "SUSPENDED", "ENDED", "TERMINATED", "CANCELLED", "SUPERSEDED"})
  void nonAwaitingContractsAlwaysReturnTheirOwnStatus(ContractStatus status) {
    ContractDocumentModel pendingDoc = document(ContractDocumentStatus.PENDING);

    assertThat(ContractSituation.deriveFrom(status, null))
        .isEqualTo(ContractSituation.valueOf(status.name()));
    assertThat(ContractSituation.deriveFrom(status, pendingDoc))
        .isEqualTo(ContractSituation.valueOf(status.name()));
  }

  @Test
  void awaitingContractWithoutDocumentReturnsAwaitingSignatures() {
    assertThat(ContractSituation.deriveFrom(ContractStatus.AWAITING_SIGNATURES, null))
        .isEqualTo(ContractSituation.AWAITING_SIGNATURES);
  }

  @Test
  void awaitingContractMapsDocumentPendingAndFailed() {
    assertThat(
            ContractSituation.deriveFrom(
                ContractStatus.AWAITING_SIGNATURES, document(ContractDocumentStatus.PENDING)))
        .isEqualTo(ContractSituation.GENERATING_DOCUMENT);
    assertThat(
            ContractSituation.deriveFrom(
                ContractStatus.AWAITING_SIGNATURES, document(ContractDocumentStatus.FAILED)))
        .isEqualTo(ContractSituation.DOCUMENT_FAILED);
  }

  @Test
  void awaitingContractWithReadyDocumentDerivesFromSignatureProgress() {
    ContractDocumentModel notSent = document(ContractDocumentStatus.READY);
    assertThat(ContractSituation.deriveFrom(ContractStatus.AWAITING_SIGNATURES, notSent))
        .isEqualTo(ContractSituation.AWAITING_SEND);

    ContractDocumentModel sendFailed = document(ContractDocumentStatus.READY);
    sendFailed.setSignatureSendFailedAt(T0);
    assertThat(ContractSituation.deriveFrom(ContractStatus.AWAITING_SIGNATURES, sendFailed))
        .isEqualTo(ContractSituation.SEND_FAILED);

    ContractDocumentModel awaitingClient = document(ContractDocumentStatus.READY);
    awaitingClient.setSignatureSentAt(T0);
    assertThat(ContractSituation.deriveFrom(ContractStatus.AWAITING_SIGNATURES, awaitingClient))
        .isEqualTo(ContractSituation.AWAITING_CLIENT);

    ContractDocumentModel awaitingDriver = document(ContractDocumentStatus.READY);
    awaitingDriver.setSignatureSentAt(T0);
    awaitingDriver.setSignatureClientSignedAt(T0.plusSeconds(60));
    assertThat(ContractSituation.deriveFrom(ContractStatus.AWAITING_SIGNATURES, awaitingDriver))
        .isEqualTo(ContractSituation.AWAITING_DRIVER);

    ContractDocumentModel finishing = document(ContractDocumentStatus.READY);
    finishing.setSignatureSentAt(T0);
    finishing.setSignatureClientSignedAt(T0.plusSeconds(60));
    finishing.setSignatureDriverSignedAt(T0.plusSeconds(120));
    assertThat(ContractSituation.deriveFrom(ContractStatus.AWAITING_SIGNATURES, finishing))
        .isEqualTo(ContractSituation.FINISHING);

    ContractDocumentModel signedStillAwaiting = document(ContractDocumentStatus.READY);
    signedStillAwaiting.setSignatureSentAt(T0);
    signedStillAwaiting.setSignatureClientSignedAt(T0.plusSeconds(60));
    signedStillAwaiting.setSignatureDriverSignedAt(T0.plusSeconds(120));
    signedStillAwaiting.setSignatureFinishedAt(T0.plusSeconds(180));
    assertThat(
            ContractSituation.deriveFrom(ContractStatus.AWAITING_SIGNATURES, signedStillAwaiting))
        .isEqualTo(ContractSituation.FINISHING);
  }

  private static ContractDocumentModel document(ContractDocumentStatus status) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setStatus(status);
    return document;
  }
}
