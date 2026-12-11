package br.com.vanep.contractdocument.mapper;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.dto.ContractDocumentResponseDTO;
import br.com.vanep.contractdocument.dto.ContractMeSignatureDTO;
import br.com.vanep.contractdocument.dto.ContractSignatureResponseDTO;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class ContractDocumentMapper {

  private final SignatureDeadlinePolicy deadlines;

  public ContractDocumentMapper(SignatureDeadlinePolicy deadlines) {
    this.deadlines = deadlines;
  }

  public ContractDocumentResponseDTO toResponse(
      ContractDocumentModel document, boolean showAdminDetails) {
    return new ContractDocumentResponseDTO(
        document.getStatus(),
        document.getTemplate().getContractType(),
        document.getTemplate().getVersion(),
        document.getStatus() == ContractDocumentStatus.READY ? document.getPdfSha256() : null,
        document.getTermsSnapshot().generatedAt(),
        showAdminDetails ? document.getFailedAt() : null,
        showAdminDetails ? document.getFailureCode() : null);
  }

  // The signing links stay out: each party gets only their own, on their turn.
  public ContractSignatureResponseDTO toSignatureResponse(
      ContractDocumentModel document, ContractStatus contractStatus, boolean showAdminDetails) {
    SignatureStatus status = SignatureStatus.deriveFrom(document, contractStatus);
    SignatureSendFailureCode sendFailureCode =
        status == SignatureStatus.SEND_FAILED
            ? visibleFailureCode(document.getSignatureSendFailureCode(), showAdminDetails)
            : null;
    return new ContractSignatureResponseDTO(
        status,
        document.isSendingRequested(),
        document.getSignatureSentAt(),
        document.getSignatureClientSignedAt(),
        document.getSignatureDriverSignedAt(),
        document.getSignatureFinishedAt(),
        deadlines.findTurnDeadline(document, status),
        contractStatus == ContractStatus.CANCELLED ? null : document.getSignedPdfSha256(),
        sendFailureCode,
        showAdminDetails ? document.getSignatureDeliveryFailedAt() : null,
        showAdminDetails ? document.getSignatureDocumentMissingAt() : null,
        document.getCancelReason(),
        showAdminDetails ? document.getCancelledAt() : null,
        document.getRefusalReason(),
        showAdminDetails ? document.getRefusalNote() : null);
  }

  public ContractMeSignatureDTO toMeSignatureResponse(
      ContractDocumentModel document, ContractStatus contractStatus) {
    SignatureStatus status = SignatureStatus.deriveFrom(document, contractStatus);
    return new ContractMeSignatureDTO(
        status, deadlines.findTurnDeadline(document, status), document.getCancelReason());
  }

  static @Nullable SignatureSendFailureCode visibleFailureCode(
      @Nullable SignatureSendFailureCode code, boolean showAdminDetails) {
    if (code == null) {
      return null;
    }
    return showAdminDetails || code.isVisibleToParty() ? code : null;
  }
}
