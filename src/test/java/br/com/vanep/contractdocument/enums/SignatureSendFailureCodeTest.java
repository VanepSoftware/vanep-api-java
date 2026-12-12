package br.com.vanep.contractdocument.enums;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.signature.enums.SignatureProviderErrorCode;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SignatureSendFailureCodeTest {

  @Test
  void exposesOnlyEmailFailureCodesToContractParties() {
    Set<SignatureSendFailureCode> partyVisible =
        Set.of(
            SignatureSendFailureCode.INVALID_CLIENT_EMAIL,
            SignatureSendFailureCode.INVALID_DRIVER_EMAIL,
            SignatureSendFailureCode.INVALID_SIGNER_EMAIL);
    for (SignatureSendFailureCode code : SignatureSendFailureCode.values()) {
      assertThat(code.isVisibleToParty()).isEqualTo(partyVisible.contains(code));
    }
  }

  @ParameterizedTest
  @CsvSource({
    "INVALID_SIGNER_EMAIL, INVALID_SIGNER_EMAIL",
    "AUTH_FAILED, PROVIDER_AUTH_FAILED",
    "REJECTED, PROVIDER_REJECTED",
    "UNAVAILABLE, PROVIDER_UNAVAILABLE"
  })
  void mapsEveryProviderErrorCodeWithoutSpecificSignerIndex(
      SignatureProviderErrorCode providerCode, SignatureSendFailureCode expected) {
    assertThat(SignatureSendFailureCode.fromProviderError(providerCode, Set.of()))
        .isEqualTo(expected);
  }

  @Test
  void mapsInvalidSignerIndexesToClientDriverOrGenericEmailCode() {
    assertThat(
            SignatureSendFailureCode.fromProviderError(
                SignatureProviderErrorCode.INVALID_SIGNER_EMAIL, Set.of(0)))
        .isEqualTo(SignatureSendFailureCode.INVALID_CLIENT_EMAIL);
    assertThat(
            SignatureSendFailureCode.fromProviderError(
                SignatureProviderErrorCode.INVALID_SIGNER_EMAIL, Set.of(1)))
        .isEqualTo(SignatureSendFailureCode.INVALID_DRIVER_EMAIL);
    assertThat(
            SignatureSendFailureCode.fromProviderError(
                SignatureProviderErrorCode.INVALID_SIGNER_EMAIL, Set.of(0, 1)))
        .isEqualTo(SignatureSendFailureCode.INVALID_SIGNER_EMAIL);
    assertThat(
            SignatureSendFailureCode.fromProviderError(
                SignatureProviderErrorCode.INVALID_SIGNER_EMAIL, Set.of(0, 2)))
        .isEqualTo(SignatureSendFailureCode.INVALID_SIGNER_EMAIL);
  }
}
