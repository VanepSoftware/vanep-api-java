package br.com.vanep.auth.dto;

import br.com.vanep.auth.validation.StrongPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PasswordChangeRequestDTO(
    @NotBlank(message = "{auth.password.current.required}") String currentPassword,
    @NotBlank(message = "{auth.signup.password.required}")
        @Size(min = 8, message = "{auth.password.reset.min}")
        @StrongPassword
        String newPassword) {}
