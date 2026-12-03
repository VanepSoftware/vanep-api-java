package br.com.vanep.location.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import org.springframework.http.HttpStatus;

public class UnsupportedCountryException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  private final String isoCode;

  public UnsupportedCountryException(String isoCode) {
    super(HttpStatus.BAD_REQUEST, "location.country.unsupported");
    this.isoCode = isoCode;
  }

  public String getIsoCode() {
    return isoCode;
  }
}
