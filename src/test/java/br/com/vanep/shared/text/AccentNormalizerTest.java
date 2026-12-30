package br.com.vanep.shared.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AccentNormalizerTest {

  @ParameterizedTest
  @CsvSource({
    "João Silva, joao silva",
    "ÁGUAS CLARAS, aguas claras",
    "Conceição, conceicao",
    "Nuñez, nunez",
    "  Maria   da  Penha , maria da penha",
    "plain, plain",
  })
  void removesAccentsCollapsesWhitespaceAndLowercases(String input, String expected) {
    assertThat(AccentNormalizer.normalize(input)).isEqualTo(expected);
  }

  @Test
  void theSqlTranslateTablesFoldEachCharacterTheSameWayAsTheJavaNormalization() {
    assertThat(AccentNormalizer.ACCENTED_CHARACTERS)
        .hasSameSizeAs(AccentNormalizer.UNACCENTED_CHARACTERS);

    for (int index = 0; index < AccentNormalizer.ACCENTED_CHARACTERS.length(); index++) {
      String accented = String.valueOf(AccentNormalizer.ACCENTED_CHARACTERS.charAt(index));
      String plain = String.valueOf(AccentNormalizer.UNACCENTED_CHARACTERS.charAt(index));

      assertThat(AccentNormalizer.normalize(accented))
          .as("accented %s", accented)
          .isEqualTo(plain.toLowerCase());
    }
  }
}
