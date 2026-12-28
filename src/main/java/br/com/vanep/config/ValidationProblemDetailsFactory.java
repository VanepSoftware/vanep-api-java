package br.com.vanep.config;

import jakarta.validation.ConstraintViolation;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;

@Component
public class ValidationProblemDetailsFactory {

  public static final String CODE = "validation.failed";

  private static final Set<String> REQUIRED_CONSTRAINTS =
      Set.of("NotBlank", "NotEmpty", "NotNull", "DriverDisplayNameRequired");

  private static final Comparator<ValidationError> VALIDATION_ERROR_ORDER =
      Comparator.comparingInt((ValidationError error) -> error.priority())
          .thenComparing(error -> error.field(), Comparator.nullsLast(Comparator.naturalOrder()))
          .thenComparing(error -> error.message());

  public ProblemDetail create(MethodArgumentNotValidException exception) {
    List<ValidationError> errors =
        exception.getBindingResult().getAllErrors().stream()
            .map(ValidationProblemDetailsFactory::toValidationError)
            .sorted(VALIDATION_ERROR_ORDER)
            .toList();
    ValidationError selected = errors.getFirst();
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, selected.message());
    problem.setProperty("code", CODE);
    if (selected.field() != null) {
      problem.setProperty("field", selected.field());
    }
    problem.setProperty("errors", errors.stream().map(error -> error.response()).toList());
    return problem;
  }

  private static ValidationError toValidationError(ObjectError error) {
    String field = error instanceof FieldError fieldError ? fieldError.getField() : null;
    String message =
        error.getDefaultMessage() != null ? error.getDefaultMessage() : error.getCode();
    return new ValidationError(field, extractCode(error), message, error.getCode());
  }

  private static String extractCode(ObjectError error) {
    if (error.contains(ConstraintViolation.class)) {
      String template = error.unwrap(ConstraintViolation.class).getMessageTemplate();
      if (template != null && template.startsWith("{") && template.endsWith("}")) {
        String key = template.substring(1, template.length() - 1);
        if (!key.startsWith("jakarta.validation.") && !key.startsWith("org.hibernate.validator.")) {
          return key;
        }
      }
    }
    return CODE;
  }

  private record ValidationError(
      @Nullable String field, String code, @Nullable String message, @Nullable String constraint) {

    int priority() {
      if (constraint == null) {
        return 2;
      }
      if (REQUIRED_CONSTRAINTS.contains(constraint)) {
        return 0;
      }
      return "Size".equals(constraint) ? 1 : 2;
    }

    Map<String, String> response() {
      Map<String, String> response = new LinkedHashMap<>();
      if (field != null) {
        response.put("field", field);
      }
      response.put("code", code);
      response.put("message", message);
      return response;
    }
  }
}
