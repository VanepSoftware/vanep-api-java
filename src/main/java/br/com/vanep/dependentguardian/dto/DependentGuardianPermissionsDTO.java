package br.com.vanep.dependentguardian.dto;

import jakarta.validation.constraints.NotNull;

public record DependentGuardianPermissionsDTO(
    @NotNull(message = "{dependent_guardian.permission.required}") Boolean canEditSchoolDays,
    @NotNull(message = "{dependent_guardian.permission.required}") Boolean canEditDetails,
    @NotNull(message = "{dependent_guardian.permission.required}") Boolean canViewContract) {}
