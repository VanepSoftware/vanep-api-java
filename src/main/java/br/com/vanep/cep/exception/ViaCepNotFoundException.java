package br.com.vanep.cep.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import org.springframework.http.HttpStatus;

public class ViaCepNotFoundException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  private final String cep;

  public ViaCepNotFoundException(String cep) {
    super(HttpStatus.NOT_FOUND, "cep.not_found");
    this.cep = cep;
  }

  public String getCep() {
    return cep;
  }
}
