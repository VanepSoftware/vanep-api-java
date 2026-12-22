package br.com.vanep.shared.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = NoPlusEmailConstraintValidator.class)
public @interface NoPlusEmail {

  String message() default "{user.email.plus_not_allowed}";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
