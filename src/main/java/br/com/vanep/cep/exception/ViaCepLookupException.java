package br.com.vanep.cep.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import org.springframework.http.HttpStatus;

public class ViaCepLookupException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  public ViaCepLookupException(String message, Throwable cause) {
    super(HttpStatus.SERVICE_UNAVAILABLE, "cep.lookup_failed", cause);
  }

  public ViaCepLookupException(String message) {
    super(HttpStatus.SERVICE_UNAVAILABLE, "cep.lookup_failed");
  }
}
