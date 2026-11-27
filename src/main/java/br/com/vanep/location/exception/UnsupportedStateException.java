package br.com.vanep.location.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import org.springframework.http.HttpStatus;

public class UnsupportedStateException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  private final String uf;

  public UnsupportedStateException(String uf) {
    super(HttpStatus.BAD_REQUEST, "location.state.unsupported");
    this.uf = uf;
  }

  public String getUf() {
    return uf;
  }
}
