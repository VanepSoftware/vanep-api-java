package br.com.vanep.signature.exception;

import br.com.vanep.signature.enums.SignatureProviderErrorCode;
import java.io.Serial;
import java.util.Collection;
import java.util.Set;
import org.jspecify.annotations.Nullable;

public class SignatureProviderException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  private final boolean permanent;
  private final SignatureProviderErrorCode errorCode;
  private final transient Set<Integer> invalidSignerIndexes;

  private SignatureProviderException(
      String message,
      @Nullable Throwable cause,
      boolean permanent,
      SignatureProviderErrorCode errorCode,
      Set<Integer> invalidSignerIndexes) {
    super(message, cause);
    this.permanent = permanent;
    this.errorCode = errorCode;
    this.invalidSignerIndexes = Set.copyOf(invalidSignerIndexes);
  }

  public static SignatureProviderException ofPermanent(String message, @Nullable Throwable cause) {
    return new SignatureProviderException(
        message, cause, true, SignatureProviderErrorCode.REJECTED, Set.of());
  }

  public static SignatureProviderException ofAuthFailure(
      String message, @Nullable Throwable cause) {
    return new SignatureProviderException(
        message, cause, true, SignatureProviderErrorCode.AUTH_FAILED, Set.of());
  }

  public static SignatureProviderException ofInvalidSignerEmail(
      String message, @Nullable Throwable cause) {
    return ofInvalidSignerEmail(message, Set.of(), cause);
  }

  public static SignatureProviderException ofInvalidSignerEmail(
      String message, Collection<Integer> invalidSignerIndexes, @Nullable Throwable cause) {
    return new SignatureProviderException(
        message,
        cause,
        true,
        SignatureProviderErrorCode.INVALID_SIGNER_EMAIL,
        Set.copyOf(invalidSignerIndexes));
  }

  public static SignatureProviderException ofTransient(String message, @Nullable Throwable cause) {
    return new SignatureProviderException(
        message, cause, false, SignatureProviderErrorCode.UNAVAILABLE, Set.of());
  }

  public boolean isPermanent() {
    return permanent;
  }

  public SignatureProviderErrorCode errorCode() {
    return errorCode;
  }

  public Set<Integer> invalidSignerIndexes() {
    return invalidSignerIndexes;
  }
}
