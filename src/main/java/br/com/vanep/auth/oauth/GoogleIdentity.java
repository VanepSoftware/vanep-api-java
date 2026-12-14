package br.com.vanep.auth.oauth;

import org.jspecify.annotations.Nullable;

public record GoogleIdentity(String subject, @Nullable String email, @Nullable String name) {}
