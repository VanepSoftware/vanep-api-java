package br.com.vanep.shared.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LikePatternsTest {

  @Test
  void wrapsTheValueForASubstringMatch() {
    assertThat(LikePatterns.contains("silva")).isEqualTo("%silva%");
  }

  @Test
  void anchorsTheValueAtTheStartForAPrefixMatch() {
    assertThat(LikePatterns.startsWith("ab12")).isEqualTo("ab12%");
  }

  @Test
  void escapesWildcardsAndTheEscapeCharacterSoTheyMatchLiterally() {
    assertThat(LikePatterns.contains("50%_off\\")).isEqualTo("%50\\%\\_off\\\\%");
    assertThat(LikePatterns.startsWith("a_b")).isEqualTo("a\\_b%");
  }
}
