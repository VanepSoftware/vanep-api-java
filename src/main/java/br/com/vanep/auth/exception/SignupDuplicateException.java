package br.com.vanep.auth.exception;

import br.com.vanep.shared.error.ApiProblemException;
import java.io.Serial;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Every duplicated sign-up field in one 409, so the client can correct them together. The root
 * {@code code} stays the first field's key, which is what a client that reads only {@code code}
 * already matches.
 */
public final class SignupDuplicateException extends ApiProblemException {

  @Serial private static final long serialVersionUID = 1L;

  private final transient List<DuplicateField> duplicates;

  public SignupDuplicateException(List<DuplicateField> duplicates) {
    super(HttpStatus.CONFLICT, duplicates.getFirst().messageKey());
    this.duplicates = List.copyOf(duplicates);
    with("field", this.duplicates.getFirst().field());
    with("errors", this.duplicates.stream().map(DuplicateField::response).toList());
  }

  public List<DuplicateField> getDuplicates() {
    return duplicates;
  }

  public record DuplicateField(String field, String messageKey, String message) {

    private Map<String, String> response() {
      Map<String, String> item = new LinkedHashMap<>();
      item.put("field", field);
      item.put("code", messageKey);
      item.put("message", message);
      return item;
    }
  }
}
