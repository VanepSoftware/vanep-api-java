package br.com.vanep.shared.text;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

public final class AccentInsensitiveMatch {

  private AccentInsensitiveMatch() {}

  public static Predicate contains(
      CriteriaBuilder cb, Expression<String> column, String foldedText) {
    return cb.like(fold(cb, column), LikePatterns.contains(foldedText), LikePatterns.ESCAPE);
  }

  public static Expression<String> fold(CriteriaBuilder cb, Expression<String> column) {
    return cb.lower(
        cb.function(
            "translate",
            String.class,
            column,
            cb.literal(AccentNormalizer.ACCENTED_CHARACTERS),
            cb.literal(AccentNormalizer.UNACCENTED_CHARACTERS)));
  }
}
