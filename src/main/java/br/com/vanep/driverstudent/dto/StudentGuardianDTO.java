package br.com.vanep.driverstudent.dto;

import org.jspecify.annotations.Nullable;

public record StudentGuardianDTO(String name, @Nullable String phone, boolean primary) {}
