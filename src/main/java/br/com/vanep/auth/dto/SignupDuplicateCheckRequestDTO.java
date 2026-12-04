package br.com.vanep.auth.dto;

import org.jspecify.annotations.Nullable;

/**
 * Fields the sign-up wizard checks before moving on. Any of them may be missing: each step sends
 * only the ones it has collected so far.
 */
public record SignupDuplicateCheckRequestDTO(
    @Nullable String email, @Nullable String document, @Nullable String phone) {}
