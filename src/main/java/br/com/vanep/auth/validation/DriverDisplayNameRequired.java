package br.com.vanep.auth.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Requires a display name when the account being completed is a driver. */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = DriverDisplayNameRequiredConstraintValidator.class)
public @interface DriverDisplayNameRequired {

  String message() default "{driver.display_name.required}";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
