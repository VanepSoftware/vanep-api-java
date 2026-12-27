package br.com.vanep.auth.validation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DriverDisplayNameRequiredConstraintValidatorTest {

  private final DriverDisplayNameRequiredConstraintValidator validator =
      new DriverDisplayNameRequiredConstraintValidator();

  @Test
  void acceptsAMissingObject() {
    assertThat(validator.isValid(null, null)).isTrue();
  }
}
