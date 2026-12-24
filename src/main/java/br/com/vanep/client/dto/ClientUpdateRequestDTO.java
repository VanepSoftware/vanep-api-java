package br.com.vanep.client.dto;

import br.com.vanep.shared.validation.NoPlusEmail;
import br.com.vanep.shared.validation.RejectJsonProperties;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import org.openapitools.jackson.nullable.JsonNullable;

@RejectJsonProperties("rating")
public record ClientUpdateRequestDTO(
    JsonNullable<@Size(max = 255, message = "{client.name.too_long}") String> name,
    JsonNullable<
            @Email(message = "{user.profile.email.invalid}") @NoPlusEmail
            @Size(max = 255, message = "{user.profile.email.too_long}") String>
        email,
    JsonNullable<Boolean> active) {

  public ClientUpdateRequestDTO {
    if (name == null) {
      name = JsonNullable.undefined();
    }
    if (email == null) {
      email = JsonNullable.undefined();
    }
    if (active == null) {
      active = JsonNullable.undefined();
    }
  }
}
