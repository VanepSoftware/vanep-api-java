package br.com.vanep.contractdocument.exception;

import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.job.handler.PermanentJobFailureException;
import br.com.vanep.signature.exception.SignatureProviderException;
import java.io.Serial;
import org.jspecify.annotations.Nullable;

public class ContractSignatureSendException extends PermanentJobFailureException {

  @Serial private static final long serialVersionUID = 1L;

  private final SignatureSendFailureCode failureCode;

  public ContractSignatureSendException(
      SignatureSendFailureCode failureCode, @Nullable String message) {
    super(message);
    this.failureCode = failureCode;
  }

  public SignatureSendFailureCode failureCode() {
    return failureCode;
  }

  public static SignatureSendFailureCode codeOf(@Nullable Throwable failure) {
    Throwable current = failure;
    while (current != null) {
      if (current instanceof ContractSignatureSendException sendException) {
        return sendException.failureCode();
      }
      if (current instanceof SignatureProviderException providerException) {
        return SignatureSendFailureCode.fromProviderError(
            providerException.errorCode(), providerException.invalidSignerIndexes());
      }
      current = current.getCause();
    }
    return SignatureSendFailureCode.UNKNOWN;
  }
}
