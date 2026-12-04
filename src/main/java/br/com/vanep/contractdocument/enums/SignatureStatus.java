package br.com.vanep.contractdocument.enums;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;

public enum SignatureStatus {
  NOT_SENT,
  SEND_FAILED,
  AWAITING_CLIENT,
  AWAITING_DRIVER,
  SIGNED,
  CANCELLED;

  public static SignatureStatus deriveFrom(
      ContractDocumentModel document, ContractStatus contractStatus) {
    if (contractStatus == ContractStatus.CANCELLED) {
      return CANCELLED;
    }
    if (contractStatus != ContractStatus.AWAITING_SIGNATURES) {
      return SIGNED;
    }
    if (document.getSignatureSentAt() == null) {
      return document.getSignatureSendFailedAt() != null ? SEND_FAILED : NOT_SENT;
    }
    return document.getSignatureClientSignedAt() == null ? AWAITING_CLIENT : AWAITING_DRIVER;
  }
}
