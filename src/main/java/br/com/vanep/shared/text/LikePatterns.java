package br.com.vanep.shared.text;

public final class LikePatterns {

  public static final char ESCAPE = '\\';

  private LikePatterns() {}

  public static String contains(String value) {
    return "%" + escape(value) + "%";
  }

  public static String startsWith(String value) {
    return escape(value) + "%";
  }

  static String escape(String value) {
    return value.replaceAll("([\\\\%_])", "\\\\$1");
  }
}
