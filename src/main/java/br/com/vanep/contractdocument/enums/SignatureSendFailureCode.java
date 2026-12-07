package br.com.vanep.contractdocument.enums;

import br.com.vanep.signature.enums.SignatureProviderErrorCode;
import java.util.Set;

public enum SignatureSendFailureCode {
  INVALID_CLIENT_EMAIL,
  INVALID_DRIVER_EMAIL,
  INVALID_SIGNER_EMAIL,
  DUPLICATE_DOCUMENT,
  PROVIDER_AUTH_FAILED,
  PROVIDER_REJECTED,
  PROVIDER_UNAVAILABLE,
  UNKNOWN;

  public boolean isVisibleToParty() {
    return this == INVALID_CLIENT_EMAIL
        || this == INVALID_DRIVER_EMAIL
        || this == INVALID_SIGNER_EMAIL;
  }

  public static SignatureSendFailureCode fromProviderError(
      SignatureProviderErrorCode code, Set<Integer> invalidSignerIndexes) {
    return switch (code) {
      case INVALID_SIGNER_EMAIL -> fromInvalidSignerIndexes(invalidSignerIndexes);
      case AUTH_FAILED -> PROVIDER_AUTH_FAILED;
      case REJECTED -> PROVIDER_REJECTED;
      case UNAVAILABLE -> PROVIDER_UNAVAILABLE;
    };
  }

  static SignatureSendFailureCode fromInvalidSignerIndexes(Set<Integer> indexes) {
    if (Set.of(0).equals(indexes)) {
      return INVALID_CLIENT_EMAIL;
    }
    if (Set.of(1).equals(indexes)) {
      return INVALID_DRIVER_EMAIL;
    }
    return INVALID_SIGNER_EMAIL;
  }
}
