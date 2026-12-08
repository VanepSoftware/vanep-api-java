package br.com.vanep.dependentguardian.dto;

import java.time.Instant;

public record GuardianInvitePreviewDTO(
    String dependentName, String ownerFirstName, Instant expiresAt, boolean possibleDuplicate) {}
