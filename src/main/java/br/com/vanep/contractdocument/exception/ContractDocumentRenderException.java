package br.com.vanep.contractdocument.exception;

import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import java.io.Serial;
import org.jspecify.annotations.Nullable;

public class ContractDocumentRenderException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  private final ContractDocumentFailureCode failureCode;

  public ContractDocumentRenderException(
      ContractDocumentFailureCode failureCode, @Nullable String message, Throwable cause) {
    super(message, cause);
    this.failureCode = failureCode;
  }

  public ContractDocumentFailureCode failureCode() {
    return failureCode;
  }

  public static ContractDocumentFailureCode codeOf(Throwable failure) {
    Throwable current = failure;
    while (current != null) {
      if (current instanceof ContractDocumentRenderException renderException) {
        return renderException.failureCode();
      }
      current = current.getCause();
    }
    return ContractDocumentFailureCode.UNKNOWN;
  }
}
