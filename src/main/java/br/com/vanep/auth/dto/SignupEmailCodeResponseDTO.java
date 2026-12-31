package br.com.vanep.auth.dto;

public record SignupEmailCodeResponseDTO(long expiresInSeconds, long resendInSeconds) {}
