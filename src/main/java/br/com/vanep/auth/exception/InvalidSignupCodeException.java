package br.com.vanep.auth.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import org.springframework.http.HttpStatus;

/** Its own type so the sign-up transaction can commit the failed attempt it was thrown for. */
public final class InvalidSignupCodeException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  public InvalidSignupCodeException() {
    super(HttpStatus.BAD_REQUEST, "auth.error.invalid_code");
  }
}
