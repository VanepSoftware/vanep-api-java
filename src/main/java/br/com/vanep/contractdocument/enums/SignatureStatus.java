package br.com.vanep.contractdocument.enums;

import br.com.vanep.contractdocument.model.ContractDocumentModel;

public enum SignatureStatus {
  NOT_SENT,
  SEND_FAILED,
  AWAITING_CLIENT,
  AWAITING_DRIVER,
  SIGNED,
  CANCELLED;

  public static SignatureStatus deriveFrom(ContractDocumentModel document) {
    if (document.getCancelReason() != null) {
      return CANCELLED;
    }
    if (document.getSignatureFinishedAt() != null) {
      return SIGNED;
    }
    if (document.getSignatureSentAt() == null) {
      return document.getSignatureSendFailedAt() != null ? SEND_FAILED : NOT_SENT;
    }
    return document.getSignatureClientSignedAt() == null ? AWAITING_CLIENT : AWAITING_DRIVER;
  }
}
