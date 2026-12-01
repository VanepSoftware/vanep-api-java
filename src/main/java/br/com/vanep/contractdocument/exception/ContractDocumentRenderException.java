package br.com.vanep.contractdocument.exception;

import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;

public class ContractDocumentRenderException extends RuntimeException {

  private final ContractDocumentFailureCode failureCode;

  public ContractDocumentRenderException(
      ContractDocumentFailureCode failureCode, String message, Throwable cause) {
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
