package br.com.vanep.auth.dto;

import br.com.vanep.shared.validation.Cpf;
import br.com.vanep.shared.validation.NoPlusEmail;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.jspecify.annotations.Nullable;

public record SignupEmailCodeRequestDTO(
    @NotBlank(message = "{auth.signup.email.required}")
        @Email(message = "{auth.signup.email.invalid}")
        @NoPlusEmail
        String email,
    @NotBlank(message = "{auth.signup.document.required}") @Cpf String document,
    @Nullable String phone) {}
