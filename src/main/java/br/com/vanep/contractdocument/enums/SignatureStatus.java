package br.com.vanep.contractdocument.enums;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;

public enum SignatureStatus {
  NOT_SENT,
  SEND_FAILED,
  AWAITING_CLIENT,
  AWAITING_DRIVER,
  // Both parties signed; the final files and the slot are checked before the contract is SIGNED.
  FINISHING,
  SIGNED,
  CANCELLED;

  public static SignatureStatus deriveFrom(
      ContractDocumentModel document, ContractStatus contractStatus) {
    return switch (contractStatus) {
      case CANCELLED -> CANCELLED;
      case SIGNED, ACTIVE, SUSPENDED, ENDED, TERMINATED, SUPERSEDED -> SIGNED;
      case AWAITING_SIGNATURES -> deriveAwaiting(document);
    };
  }

  private static SignatureStatus deriveAwaiting(ContractDocumentModel document) {
    if (!document.isSent()) {
      return document.getSignatureSendFailedAt() != null ? SEND_FAILED : NOT_SENT;
    }
    if (document.getSignatureDriverSignedAt() != null) {
      return FINISHING;
    }
    return document.getSignatureClientSignedAt() == null ? AWAITING_CLIENT : AWAITING_DRIVER;
  }
}
