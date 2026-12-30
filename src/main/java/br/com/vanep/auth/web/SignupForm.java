package br.com.vanep.auth.web;

import br.com.vanep.auth.dto.SignupCompletionFields;
import br.com.vanep.auth.validation.DriverDisplayNameRequired;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.validation.Cpf;
import br.com.vanep.user.enums.Gender;
import br.com.vanep.user.enums.UserType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;

@Getter
@Setter
@DriverDisplayNameRequired
public class SignupForm implements SignupCompletionFields {

  @NotNull(message = "{auth.signup.type.required}")
  private UserType type;

  private String name;

  @NotBlank(message = "{auth.signup.document.required}")
  @Cpf
  private String document;

  private @Nullable String phone;

  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate birthDate;

  private Gender gender;

  @AssertTrue(message = "{auth.signup.terms.required}")
  private boolean acceptTerms;

  @Size(max = DriverModel.DISPLAY_NAME_MAX, message = "{driver.display_name.too_long}")
  private String displayName;

  private String cnpj;

  private Integer experienceYears;

  /** Admin is a valid {@link UserType}, but it is provisioned internally, never by sign-up. */
  @AssertTrue(message = "{auth.signup.type.notSelfService}")
  public boolean isSelfServiceType() {
    return type != UserType.ADMIN;
  }
}
