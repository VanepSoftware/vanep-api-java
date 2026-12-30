package br.com.vanep.shared.time;

import java.time.LocalDate;
import java.time.Period;
import org.jspecify.annotations.Nullable;

public final class PersonAges {

  private PersonAges() {}

  public static @Nullable Integer ageOn(@Nullable LocalDate birthDate, LocalDate today) {
    if (birthDate == null || birthDate.isAfter(today)) {
      return null;
    }
    return Period.between(birthDate, today).getYears();
  }
}
