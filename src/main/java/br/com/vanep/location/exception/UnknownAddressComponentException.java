package br.com.vanep.location.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import java.util.List;
import org.springframework.http.HttpStatus;

public class UnknownAddressComponentException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  private final String componentName;
  private final transient List<String> types;

  public UnknownAddressComponentException(String componentName, List<String> types) {
    super(HttpStatus.BAD_REQUEST, "location.component.unknown_type");
    this.componentName = componentName;
    this.types = List.copyOf(types);
  }

  public String getComponentName() {
    return componentName;
  }

  public List<String> getTypes() {
    return types;
  }
}
