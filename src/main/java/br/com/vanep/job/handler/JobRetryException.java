package br.com.vanep.job.handler;

import java.io.Serial;
import java.util.Optional;

public class JobRetryException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  private final transient Object replacementPayload;

  public JobRetryException(String message, Object replacementPayload) {
    super(message);
    this.replacementPayload = replacementPayload;
  }

  public Optional<Object> replacementPayload() {
    return Optional.ofNullable(replacementPayload);
  }
}
