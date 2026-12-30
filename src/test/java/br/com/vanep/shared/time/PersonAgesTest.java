package br.com.vanep.shared.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PersonAgesTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 10, 21);

  @Test
  void countsOnlyFullYears() {
    assertThat(PersonAges.ageOn(LocalDate.of(2018, 7, 21), TODAY)).isEqualTo(8);
  }

  @Test
  void countsTheNewYearOnTheBirthday() {
    assertThat(PersonAges.ageOn(LocalDate.of(2017, 10, 21), TODAY)).isEqualTo(9);
  }

  @Test
  void doesNotCountTheNewYearOnTheDayBeforeTheBirthday() {
    assertThat(PersonAges.ageOn(LocalDate.of(2017, 10, 22), TODAY)).isEqualTo(8);
  }

  @Test
  void handlesLeapDayBirthDates() {
    LocalDate leapBirth = LocalDate.of(2016, 2, 29);

    assertThat(PersonAges.ageOn(leapBirth, LocalDate.of(2026, 2, 28))).isEqualTo(9);
    assertThat(PersonAges.ageOn(leapBirth, LocalDate.of(2026, 3, 1))).isEqualTo(10);
    assertThat(PersonAges.ageOn(leapBirth, LocalDate.of(2024, 2, 29))).isEqualTo(8);
  }

  @Test
  void returnsNullWhenBirthDateIsMissingOrInTheFuture() {
    assertThat(PersonAges.ageOn(null, TODAY)).isNull();
    assertThat(PersonAges.ageOn(TODAY.plusDays(1), TODAY)).isNull();
  }
}
