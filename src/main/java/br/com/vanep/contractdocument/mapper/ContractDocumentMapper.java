package br.com.vanep.contractdocument.mapper;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.dto.ContractDocumentResponseDTO;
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

  public ContractDocumentResponseDTO toResponse(ContractDocumentModel document) {
    return new ContractDocumentResponseDTO(
        document.getStatus(),
        document.getTemplate().getContractType(),
        document.getTemplate().getVersion(),
        document.getStatus() == ContractDocumentStatus.READY ? document.getPdfSha256() : null,
        document.getTermsSnapshot().generatedAt());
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
        document.getSignatureSentAt(),
        document.getSignatureClientSignedAt(),
        document.getSignatureDriverSignedAt(),
        deadlines.findTurnDeadline(document, status),
        contractStatus == ContractStatus.CANCELLED ? null : document.getSignedPdfSha256(),
        sendFailureCode,
        document.getCancelReason(),
        document.getRefusalReason(),
        showAdminDetails ? document.getRefusalNote() : null);
  }

  static @Nullable SignatureSendFailureCode visibleFailureCode(
      @Nullable SignatureSendFailureCode code, boolean showAdminDetails) {
    if (code == null) {
      return null;
    }
    return showAdminDetails || code.isVisibleToParty() ? code : null;
  }
}
