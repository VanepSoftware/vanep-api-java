package br.com.vanep.auth.web;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class DriverSignupForm extends AccountSignupForm {
  private String cnpj;

  private Integer experienceYears;
}
