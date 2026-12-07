package br.com.vanep.contractsignature.dto;

import java.time.Instant;

public record SignatureLinkResponseDTO(String url, Instant deadlineAt) {}
