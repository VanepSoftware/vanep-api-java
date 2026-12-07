package br.com.vanep.signature.exception;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.signature.enums.SignatureProviderErrorCode;
import java.util.List;
import org.junit.jupiter.api.Test;

class SignatureProviderExceptionTest {

  @Test
  void carriesTheErrorCodePermanenceAndInvalidSignerIndexesOfEachFailureKind() {
    SignatureProviderException transientFailure =
        SignatureProviderException.ofTransient("Timed out", null);
    assertThat(transientFailure.isPermanent()).isFalse();
    assertThat(transientFailure.errorCode()).isEqualTo(SignatureProviderErrorCode.UNAVAILABLE);
    assertThat(transientFailure.invalidSignerIndexes()).isEmpty();

    SignatureProviderException rejected = SignatureProviderException.ofPermanent("Bad input", null);
    assertThat(rejected.isPermanent()).isTrue();
    assertThat(rejected.errorCode()).isEqualTo(SignatureProviderErrorCode.REJECTED);
    assertThat(rejected.invalidSignerIndexes()).isEmpty();

    SignatureProviderException authFailure =
        SignatureProviderException.ofAuthFailure("Unauthorized", null);
    assertThat(authFailure.isPermanent()).isTrue();
    assertThat(authFailure.errorCode()).isEqualTo(SignatureProviderErrorCode.AUTH_FAILED);
    assertThat(authFailure.invalidSignerIndexes()).isEmpty();

    SignatureProviderException invalidUnspecified =
        SignatureProviderException.ofInvalidSignerEmail("format_is_invalid", null);
    assertThat(invalidUnspecified.isPermanent()).isTrue();
    assertThat(invalidUnspecified.errorCode())
        .isEqualTo(SignatureProviderErrorCode.INVALID_SIGNER_EMAIL);
    assertThat(invalidUnspecified.invalidSignerIndexes()).isEmpty();

    SignatureProviderException invalidClient =
        SignatureProviderException.ofInvalidSignerEmail("format_is_invalid", List.of(0), null);
    assertThat(invalidClient.isPermanent()).isTrue();
    assertThat(invalidClient.errorCode())
        .isEqualTo(SignatureProviderErrorCode.INVALID_SIGNER_EMAIL);
    assertThat(invalidClient.invalidSignerIndexes()).containsExactly(0);
  }
}
