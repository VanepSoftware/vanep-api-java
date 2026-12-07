package br.com.vanep.signature.gateway;

import org.jspecify.annotations.Nullable;

public record Signer(String email, String name, @Nullable String cpf) {}
