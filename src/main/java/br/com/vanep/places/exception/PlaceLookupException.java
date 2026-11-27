package br.com.vanep.places.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import org.springframework.http.HttpStatus;

public class PlaceLookupException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  public PlaceLookupException(String message, Throwable cause) {
    super(HttpStatus.SERVICE_UNAVAILABLE, "location.place.lookup_failed", cause);
  }

  public PlaceLookupException(String message) {
    super(HttpStatus.SERVICE_UNAVAILABLE, "location.place.lookup_failed");
  }
}
