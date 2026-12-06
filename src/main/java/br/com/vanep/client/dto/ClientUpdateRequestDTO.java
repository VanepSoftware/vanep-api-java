package br.com.vanep.client.dto;

import br.com.vanep.shared.validation.NoPlusEmail;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.openapitools.jackson.nullable.JsonNullable;

public record ClientUpdateRequestDTO(
    JsonNullable<@Size(max = 255, message = "{client.name.too_long}") String> name,
    JsonNullable<
            @Email(message = "{user.profile.email.invalid}") @NoPlusEmail
            @Size(max = 255, message = "{user.profile.email.too_long}") String>
        email,
    JsonNullable<BigDecimal> rating,
    JsonNullable<Boolean> active) {

  public ClientUpdateRequestDTO {
    if (name == null) {
      name = JsonNullable.undefined();
    }
    if (email == null) {
      email = JsonNullable.undefined();
    }
    if (rating == null) {
      rating = JsonNullable.undefined();
    }
    if (active == null) {
      active = JsonNullable.undefined();
    }
  }
}
