package br.com.vanep.shared.text;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class AccentNormalizer {

  // The translate() arguments of the SQL side (see V23): the database has no unaccent extension.
  public static final String ACCENTED_CHARACTERS =
      "ÁÀÂÃÄáàâãäÉÈÊËéèêëÍÌÎÏíìîïÓÒÔÕÖóòôõöÚÙÛÜúùûüÇçÑñ";
  public static final String UNACCENTED_CHARACTERS =
      "AAAAAaaaaaEEEEeeeeIIIIiiiiOOOOOoooooUUUUuuuuCcNn";

  private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
  private static final Pattern REPEATED_WHITESPACE = Pattern.compile("\\s+");

  private AccentNormalizer() {}

  public static String normalize(String text) {
    String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
    String withoutAccents = COMBINING_MARKS.matcher(decomposed).replaceAll("");
    String collapsed = REPEATED_WHITESPACE.matcher(withoutAccents.trim()).replaceAll(" ");
    return collapsed.toLowerCase(Locale.ROOT);
  }
}
