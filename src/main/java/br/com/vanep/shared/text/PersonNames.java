package br.com.vanep.shared.text;

import java.util.List;

public final class PersonNames {

  private PersonNames() {}

  public static String findFirstName(String name) {
    return name.strip().split("\\s+", 2)[0];
  }

  public static String join(List<String> names) {
    if (names.size() == 1) {
      return names.getFirst();
    }
    return String.join(", ", names.subList(0, names.size() - 1)) + " e " + names.getLast();
  }
}
