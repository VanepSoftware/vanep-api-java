package br.com.vanep.user.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UserLookupServiceTest {

  @Test
  void normalizeTermIsNullForNullAndBlank() {
    assertThat(UserLookupService.normalizeTerm(null)).isNull();
    assertThat(UserLookupService.normalizeTerm("   ")).isNull();
  }

  @Test
  void normalizeTermStripsAndLowerCases() {
    assertThat(UserLookupService.normalizeTerm("  Maria@Example.COM "))
        .isEqualTo("maria@example.com");
  }

  @Test
  void likePatternEscapesWildcardsSoTheyMatchLiterally() {
    assertThat(UserLookupService.likePattern("100%_a\\b")).isEqualTo("%100\\%\\_a\\\\b%");
    assertThat(UserLookupService.likePattern(null)).isNull();
  }

  @Test
  void cpfDigitsAcceptsAFormattedOrBareCpf() {
    assertThat(UserLookupService.cpfDigits("529.982.247-25")).isEqualTo("52998224725");
    assertThat(UserLookupService.cpfDigits("52998224725")).isEqualTo("52998224725");
  }

  @Test
  void cpfDigitsIgnoresPartialNumbersAndText() {
    assertThat(UserLookupService.cpfDigits("529.982")).isNull();
    assertThat(UserLookupService.cpfDigits("maria")).isNull();
    assertThat(UserLookupService.cpfDigits(null)).isNull();
  }
}
