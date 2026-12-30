package br.com.vanep.location;

import br.com.vanep.shared.text.AccentNormalizer;

public final class LocationNameNormalizer {
  private LocationNameNormalizer() {}

  public static String normalize(String name) {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("Nome de lugar não pode ser nulo ou vazio.");
    }
    return AccentNormalizer.normalize(name);
  }
}
