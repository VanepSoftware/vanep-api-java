package br.com.vanep.job.handler;

import org.jspecify.annotations.Nullable;

public class PermanentJobFailureException extends RuntimeException {

  public PermanentJobFailureException(@Nullable String message) {
    super(message);
  }

  public PermanentJobFailureException(@Nullable String message, Throwable cause) {
    super(message, cause);
  }
}
