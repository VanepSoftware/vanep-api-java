package br.com.vanep.shared.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class NoPlusEmailConstraintValidator implements ConstraintValidator<NoPlusEmail, String> {

  @Override
  public boolean isValid(String value, ConstraintValidatorContext context) {
    if (value == null || value.isBlank()) {
      // @NotBlank owns empty messages
      return true;
    }
    return !value.contains("+");
  }
}
