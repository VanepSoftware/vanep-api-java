package br.com.vanep.contractdocument.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.dto.ContractSignatureResponseDTO;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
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

    assertThat(mapper.toResponse(document).status()).isEqualTo(status);
    assertThat(mapper.toResponse(document).pdfSha256())
        .isEqualTo(status == ContractDocumentStatus.READY ? "a".repeat(64) : null);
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
  void hidesSignedPdfHashOnCancelledContractsEvenWhenStoredAsRecord() {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignedPdfSha256("b".repeat(64));

    assertThat(
            mapper.toSignatureResponse(document, ContractStatus.CANCELLED, true).signedPdfSha256())
        .isNull();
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
}
