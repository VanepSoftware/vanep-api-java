package br.com.vanep.contract.enums;

import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import org.jspecify.annotations.Nullable;

public enum ContractSituation {
  GENERATING_DOCUMENT,
  DOCUMENT_FAILED,
  AWAITING_SEND,
  SEND_FAILED,
  AWAITING_CLIENT,
  AWAITING_DRIVER,
  FINISHING,
  AWAITING_SIGNATURES,
  SIGNED,
  ACTIVE,
  SUSPENDED,
  ENDED,
  TERMINATED,
  CANCELLED,
  SUPERSEDED;

  public static ContractSituation deriveFrom(
      ContractStatus status, @Nullable ContractDocumentModel document) {
    return switch (status) {
      case SIGNED -> SIGNED;
      case ACTIVE -> ACTIVE;
      case SUSPENDED -> SUSPENDED;
      case ENDED -> ENDED;
      case TERMINATED -> TERMINATED;
      case CANCELLED -> CANCELLED;
      case SUPERSEDED -> SUPERSEDED;
      case AWAITING_SIGNATURES -> deriveAwaiting(document);
    };
  }

  private static ContractSituation deriveAwaiting(@Nullable ContractDocumentModel document) {
    if (document == null) {
      return AWAITING_SIGNATURES;
    }
    return switch (document.getStatus()) {
      case PENDING -> GENERATING_DOCUMENT;
      case FAILED -> DOCUMENT_FAILED;
      case READY ->
          deriveFromSignature(
              SignatureStatus.deriveFrom(document, ContractStatus.AWAITING_SIGNATURES));
    };
  }

  private static ContractSituation deriveFromSignature(SignatureStatus signatureStatus) {
    return switch (signatureStatus) {
      case NOT_SENT -> AWAITING_SEND;
      case SEND_FAILED -> SEND_FAILED;
      case AWAITING_CLIENT -> AWAITING_CLIENT;
      case AWAITING_DRIVER -> AWAITING_DRIVER;
      case FINISHING, SIGNED -> FINISHING;
      case CANCELLED -> AWAITING_SIGNATURES;
    };
  }
}
