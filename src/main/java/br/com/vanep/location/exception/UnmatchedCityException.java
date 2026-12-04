package br.com.vanep.location.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import org.springframework.http.HttpStatus;

public class UnmatchedCityException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  private final String uf;
  private final String googleCityName;
  private final String placeId;

  public UnmatchedCityException(String uf, String googleCityName, String placeId) {
    super(HttpStatus.BAD_REQUEST, "location.city.unmatched");
    this.uf = uf;
    this.googleCityName = googleCityName;
    this.placeId = placeId;
  }

  public String getUf() {
    return uf;
  }

  public String getGoogleCityName() {
    return googleCityName;
  }

  public String getPlaceId() {
    return placeId;
  }
}
