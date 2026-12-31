package br.com.vanep.clientlookup.repository;

import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.shared.text.AccentNormalizer;
import br.com.vanep.shared.validation.CpfValidator;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

public record ClientSearchFilter(
    @Nullable String text, Set<ClientContractState> contractStates, @Nullable Instant createdFrom) {

  static final int CPF_LENGTH = 11;
  static final int PHONE_MIN_DIGITS = 8;
  private static final int NATIONAL_PHONE_MAX_DIGITS = 11;
  private static final String BRAZIL_CODE = "55";
  private static final Pattern NUMBER_LIKE = Pattern.compile("[\\d\\s().+-]+");

  public ClientSearchFilter {
    text = text == null || text.isBlank() ? null : text.strip();
    contractStates =
        contractStates.stream().filter(Objects::nonNull).collect(Collectors.toUnmodifiableSet());
  }

  public static ClientSearchFilter none() {
    return new ClientSearchFilter(null, Set.of(), null);
  }

  @Nullable String foldedText() {
    return text == null ? null : AccentNormalizer.normalize(text);
  }

  @Nullable String cpf() {
    String digits = digits();
    return digits != null && digits.length() == CPF_LENGTH ? digits : null;
  }

  @Nullable String phoneDigits() {
    String digits = digits();
    if (digits == null || digits.length() < PHONE_MIN_DIGITS) {
      return null;
    }
    return digits.length() > NATIONAL_PHONE_MAX_DIGITS && digits.startsWith(BRAZIL_CODE)
        ? digits.substring(BRAZIL_CODE.length())
        : digits;
  }

  private @Nullable String digits() {
    return text != null && NUMBER_LIKE.matcher(text).matches()
        ? CpfValidator.normalize(text)
        : null;
  }
}
