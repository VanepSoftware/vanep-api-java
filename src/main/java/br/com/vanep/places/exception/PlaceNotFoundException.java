package br.com.vanep.places.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import org.springframework.http.HttpStatus;

public class PlaceNotFoundException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  private final String placeId;

  public PlaceNotFoundException(String placeId) {
    super(HttpStatus.BAD_REQUEST, "location.place.not_found");
    this.placeId = placeId;
  }

  public String getPlaceId() {
    return placeId;
  }
}
