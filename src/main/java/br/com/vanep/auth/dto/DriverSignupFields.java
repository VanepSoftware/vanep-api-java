package br.com.vanep.auth.dto;

/** Driver data every sign-up channel carries, so the role record is created the same way. */
public interface DriverSignupFields {

  String getDisplayName();

  String getCnpj();

  Integer getExperienceYears();
}
