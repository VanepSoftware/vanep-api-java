package br.com.vanep.auth.validation;

import br.com.vanep.auth.dto.SignupCompletionFields;
import br.com.vanep.user.enums.UserType;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class DriverDisplayNameRequiredConstraintValidator
    implements ConstraintValidator<DriverDisplayNameRequired, SignupCompletionFields> {

  @Override
  public boolean isValid(SignupCompletionFields fields, ConstraintValidatorContext context) {
    if (fields == null || fields.getType() != UserType.DRIVER) {
      return true;
    }
    String displayName = fields.getDisplayName();
    if (displayName != null && !displayName.isBlank()) {
      return true;
    }
    context.disableDefaultConstraintViolation();
    context
        .buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
        .addPropertyNode("displayName")
        .addConstraintViolation();
    return false;
  }
}
