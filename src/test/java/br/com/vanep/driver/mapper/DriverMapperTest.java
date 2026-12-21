package br.com.vanep.driver.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.driverrating.dto.DriverRatingStarCountDTO;
import java.time.DayOfWeek;
import java.util.List;
import org.junit.jupiter.api.Test;

class DriverMapperTest {

  private final DriverMapper mapper = new DriverMapper();

  @Test
  void listsEveryStarFromFiveDownToOneWithZeroForTheMissingOnes() {
    assertThat(
            mapper.toRatingBreakdown(
                List.of(new DriverRatingStarCountDTO(4, 3), new DriverRatingStarCountDTO(5, 2))))
        .containsExactly(
            new DriverRatingStarCountDTO(5, 2),
            new DriverRatingStarCountDTO(4, 3),
            new DriverRatingStarCountDTO(3, 0),
            new DriverRatingStarCountDTO(2, 0),
            new DriverRatingStarCountDTO(1, 0));
  }

  @Test
  void aDriverWithoutRatingsHasEveryStarAtZero() {
    assertThat(mapper.toRatingBreakdown(List.of()))
        .extracting(DriverRatingStarCountDTO::count)
        .containsOnly(0L);
  }

  @Test
  void showsTheAuthorByFirstNameAndTheInitialOfTheLastName() {
    assertThat(mapper.toPublicAuthorName("Patrícia Souza Lima")).isEqualTo("Patrícia L.");
    assertThat(mapper.toPublicAuthorName("  rodrigo   moura ")).isEqualTo("rodrigo M.");
    assertThat(mapper.toPublicAuthorName("Bruno")).isEqualTo("Bruno");
  }

  @Test
  void keepsTheRecognizedWorkDaysInWeekOrder() {
    assertThat(mapper.toWorkDays(List.of("friday", " MONDAY ", "domingo", "WEDNESDAY")))
        .containsExactly(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);
    assertThat(mapper.toWorkDays(null)).isEmpty();
  }
}
