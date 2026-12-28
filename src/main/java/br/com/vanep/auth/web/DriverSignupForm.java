package br.com.vanep.auth.web;

import br.com.vanep.driver.model.DriverModel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class DriverSignupForm extends AccountSignupForm {
  @NotBlank(message = "{driver.display_name.required}")
  @Size(max = DriverModel.DISPLAY_NAME_MAX, message = "{driver.display_name.too_long}")
  private String displayName;

  private String cnpj;

  private Integer experienceYears;
}
