package br.com.vanep.location.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import org.springframework.http.HttpStatus;

public class PlaceNotResolvableException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  private final String missingLevel;

  public PlaceNotResolvableException(String missingLevel) {
    super(HttpStatus.BAD_REQUEST, "location.place.not_resolvable");
    this.missingLevel = missingLevel;
  }

  public String getMissingLevel() {
    return missingLevel;
  }
}
