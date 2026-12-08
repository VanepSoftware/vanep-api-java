package br.com.vanep.dependentguardian.dto;

import br.com.vanep.dependentguardian.enums.DependentGuardianStatus;
import br.com.vanep.dependentguardian.model.DependentGuardianModel;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** The owner's view of the secondary guardian; the code only while nobody used it. */
public record DependentGuardianResponseDTO(
    DependentGuardianStatus status,
    @Nullable String code,
    Instant expiresAt,
    @Nullable String guardianName,
    boolean canEditSchoolDays,
    boolean canEditDetails,
    boolean canViewContract) {

  public static DependentGuardianResponseDTO of(
      DependentGuardianModel guardian, @Nullable String guardianName) {
    return new DependentGuardianResponseDTO(
        guardian.getStatus(),
        guardian.getStatus() == DependentGuardianStatus.INVITED ? guardian.getCode() : null,
        guardian.getExpiresAt(),
        guardianName,
        guardian.isCanEditSchoolDays(),
        guardian.isCanEditDetails(),
        guardian.isCanViewContract());
  }
}
