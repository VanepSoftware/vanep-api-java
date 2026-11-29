package br.com.vanep.auth.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class DriverSignupRequestDTO extends AccountSignupRequestDTO implements DriverSignupFields {
  private String cnpj;

  private Integer experienceYears;
}
