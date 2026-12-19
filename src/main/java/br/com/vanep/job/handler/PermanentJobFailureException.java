package br.com.vanep.job.handler;

import java.io.Serial;
import org.jspecify.annotations.Nullable;

public class PermanentJobFailureException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  public PermanentJobFailureException(@Nullable String message) {
    super(message);
  }

  public PermanentJobFailureException(@Nullable String message, Throwable cause) {
    super(message, cause);
  }
}
