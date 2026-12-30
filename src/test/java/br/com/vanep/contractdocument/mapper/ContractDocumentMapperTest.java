package br.com.vanep.contractdocument.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.dto.ContractDocumentResponseDTO;
import br.com.vanep.contractdocument.dto.ContractMeSignatureDTO;
import br.com.vanep.contractdocument.dto.ContractSignatureResponseDTO;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ContractDocumentMapperTest {

  private final ContractDocumentMapper mapper =
      new ContractDocumentMapper(new SignatureDeadlinePolicy(Duration.ofHours(48)));

  @ParameterizedTest
  @EnumSource(ContractDocumentStatus.class)
  void exposesThePdfHashOnlyWhenReady(ContractDocumentStatus status) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setStatus(status);
    document.setTemplate(new ContractTemplateModel());
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setPdfSha256("a".repeat(64));

    assertThat(mapper.toResponse(document, false).status()).isEqualTo(status);
    assertThat(mapper.toResponse(document, false).pdfSha256())
        .isEqualTo(status == ContractDocumentStatus.READY ? "a".repeat(64) : null);
  }

  @Test
  void exposesDocumentFailureDetailsOnlyWhenAdminDetailsAllowed() {
    Instant failedAt = Instant.parse("2027-01-11T12:00:00Z");
    ContractDocumentModel document = new ContractDocumentModel();
    document.setStatus(ContractDocumentStatus.FAILED);
    document.setTemplate(new ContractTemplateModel());
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setFailedAt(failedAt);
    document.setFailureCode(ContractDocumentFailureCode.STORAGE_FAILED);

    ContractDocumentResponseDTO partyView = mapper.toResponse(document, false);
    assertThat(partyView.failedAt()).isNull();
    assertThat(partyView.failureCode()).isNull();

    ContractDocumentResponseDTO adminView = mapper.toResponse(document, true);
    assertThat(adminView.failedAt()).isEqualTo(failedAt);
    assertThat(adminView.failureCode()).isEqualTo(ContractDocumentFailureCode.STORAGE_FAILED);
  }

  @Test
  void exposesSendRequestedAndFinishedAtToEveryoneAndDiagnosticTimestampsOnlyToAdmins() {
    Instant sentAt = Instant.parse("2027-01-11T12:00:00Z");
    Instant deliveryFailedAt = sentAt.plusSeconds(30);
    Instant documentMissingAt = sentAt.plusSeconds(60);
    Instant finishedAt = sentAt.plusSeconds(180);
    Instant cancelledAt = sentAt.plusSeconds(240);

    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignatureSendJobToken("send-job-1");
    document.setSignatureSentAt(sentAt);
    document.setSignatureClientSignedAt(sentAt.plusSeconds(90));
    document.setSignatureDriverSignedAt(sentAt.plusSeconds(120));
    document.setSignatureFinishedAt(finishedAt);
    document.setSignatureDeliveryFailedAt(deliveryFailedAt);
    document.setSignatureDocumentMissingAt(documentMissingAt);
    document.setCancelReason(ContractCancelReason.CLIENT_REFUSED);
    document.setRefusalReason(ContractRefusalReason.OTHER);
    document.setRefusalNote("Need to reschedule");
    document.setCancelledAt(cancelledAt);

    ContractSignatureResponseDTO partyView =
        mapper.toSignatureResponse(document, ContractStatus.CANCELLED, false);
    assertThat(partyView.sendRequested()).isTrue();
    assertThat(partyView.finishedAt()).isEqualTo(finishedAt);
    assertThat(partyView.deliveryFailedAt()).isNull();
    assertThat(partyView.documentMissingAt()).isNull();
    assertThat(partyView.cancelledAt()).isNull();
    assertThat(partyView.refusalNote()).isNull();

    ContractSignatureResponseDTO adminView =
        mapper.toSignatureResponse(document, ContractStatus.CANCELLED, true);
    assertThat(adminView.sendRequested()).isTrue();
    assertThat(adminView.finishedAt()).isEqualTo(finishedAt);
    assertThat(adminView.deliveryFailedAt()).isEqualTo(deliveryFailedAt);
    assertThat(adminView.documentMissingAt()).isEqualTo(documentMissingAt);
    assertThat(adminView.cancelledAt()).isEqualTo(cancelledAt);
    assertThat(adminView.refusalNote()).isEqualTo("Need to reschedule");

    ContractDocumentModel neverRequested = new ContractDocumentModel();
    assertThat(
            mapper
                .toSignatureResponse(neverRequested, ContractStatus.AWAITING_SIGNATURES, false)
                .sendRequested())
        .isFalse();
  }

  @ParameterizedTest
  @EnumSource(SignatureSendFailureCode.class)
  void exposesOnlyActionableSendFailureCodeToPartiesAndEveryCodeToAdmins(
      SignatureSendFailureCode code) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignatureSendFailureCode(code);
    document.setSignatureSendFailedAt(Instant.parse("2027-01-11T12:00:00Z"));

    ContractSignatureResponseDTO partyView =
        mapper.toSignatureResponse(document, ContractStatus.AWAITING_SIGNATURES, false);
    assertThat(partyView.status()).isEqualTo(SignatureStatus.SEND_FAILED);
    assertThat(partyView.deadlineAt()).isNull();
    assertThat(partyView.sendFailureCode()).isEqualTo(code.isVisibleToParty() ? code : null);

    ContractSignatureResponseDTO adminView =
        mapper.toSignatureResponse(document, ContractStatus.AWAITING_SIGNATURES, true);
    assertThat(adminView.status()).isEqualTo(SignatureStatus.SEND_FAILED);
    assertThat(adminView.sendFailureCode()).isEqualTo(code);
  }

  @Test
  void hidesSendFailureCodeOnceContractLeavesSendFailed() {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignatureSendFailureCode(SignatureSendFailureCode.INVALID_SIGNER_EMAIL);
    document.setSignatureSendFailedAt(Instant.parse("2027-01-11T12:00:00Z"));

    ContractSignatureResponseDTO cancelled =
        mapper.toSignatureResponse(document, ContractStatus.CANCELLED, true);
    assertThat(cancelled.status()).isEqualTo(SignatureStatus.CANCELLED);
    assertThat(cancelled.sendFailureCode()).isNull();
  }

  @Test
  void showsSignedPdfHashInEveryStatusOnceTheFileIsStored() {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignedPdfSha256("b".repeat(64));

    assertThat(
            mapper.toSignatureResponse(document, ContractStatus.CANCELLED, false).signedPdfSha256())
        .isEqualTo("b".repeat(64));
    assertThat(mapper.toSignatureResponse(document, ContractStatus.SIGNED, false).signedPdfSha256())
        .isEqualTo("b".repeat(64));
  }

  @Test
  void finishingStatusHasNoRunningDeadline() {
    Instant sentAt = Instant.parse("2027-01-11T12:00:00Z");
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignatureSentAt(sentAt);
    document.setSignatureClientSignedAt(sentAt.plusSeconds(60));
    document.setSignatureDriverSignedAt(sentAt.plusSeconds(120));

    ContractSignatureResponseDTO response =
        mapper.toSignatureResponse(document, ContractStatus.AWAITING_SIGNATURES, false);
    assertThat(response.status()).isEqualTo(SignatureStatus.FINISHING);
    assertThat(response.deadlineAt()).isNull();
  }

  @Test
  void theListSignatureCarriesTheStatusDeadlineAndCancelReasonOfTheDocument() {
    Instant sentAt = Instant.parse("2027-01-11T12:00:00Z");
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignatureSentAt(sentAt);
    document.setSignatureClientSignedAt(sentAt.plusSeconds(60));
    document.setCancelReason(ContractCancelReason.CLIENT_REFUSED);

    ContractMeSignatureDTO awaitingDriver =
        mapper.toMeSignatureResponse(document, ContractStatus.AWAITING_SIGNATURES);
    assertThat(awaitingDriver.status()).isEqualTo(SignatureStatus.AWAITING_DRIVER);
    assertThat(awaitingDriver.deadlineAt())
        .isEqualTo(sentAt.plusSeconds(60).plus(Duration.ofHours(48)));
    assertThat(awaitingDriver.cancelReason()).isEqualTo(ContractCancelReason.CLIENT_REFUSED);

    ContractMeSignatureDTO cancelled =
        mapper.toMeSignatureResponse(document, ContractStatus.CANCELLED);
    assertThat(cancelled.status()).isEqualTo(SignatureStatus.CANCELLED);
    assertThat(cancelled.deadlineAt()).isNull();
  }
}
