package br.com.vanep.auth.dto;

import br.com.vanep.auth.validation.StrongPassword;
import br.com.vanep.shared.validation.Cpf;
import br.com.vanep.shared.validation.NoPlusEmail;
import br.com.vanep.user.enums.Gender;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

@Getter
@Setter
public class AccountSignupRequestDTO {

  @NotBlank(message = "{auth.signup.name.required}")
  private String name;

  @NotBlank(message = "{auth.signup.email.required}")
  @Email(message = "{auth.signup.email.invalid}")
  @NoPlusEmail
  private String email;

  @NotBlank(message = "{auth.signup.password.required}")
  @Size(min = 6, message = "{auth.signup.password.min}")
  @StrongPassword
  private String password;

  @NotBlank(message = "{auth.signup.document.required}")
  @Cpf
  private String document;

  private String phone;

  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate birthDate;

  private Gender gender;

  /** Sent to the e-mail before the account exists. The web form does not use it. */
  @NotBlank(message = "{auth.code.required}")
  private String code;

  @AssertTrue(message = "{auth.signup.terms.required}")
  private boolean acceptTerms;
}
