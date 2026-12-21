package br.com.vanep.dependentguardian.dto;

import br.com.vanep.dependentguardian.model.DependentGuardianModel;
import org.jspecify.annotations.Nullable;

public record DependentGuardianAccessDTO(
    @Nullable String ownerName,
    boolean canEditSchoolDays,
    boolean canEditDetails,
    boolean canViewContract) {

  public static DependentGuardianAccessDTO of(
      DependentGuardianModel guardian, @Nullable String ownerName) {
    return new DependentGuardianAccessDTO(
        ownerName,
        guardian.isCanEditSchoolDays(),
        guardian.isCanEditDetails(),
        guardian.isCanViewContract());
  }
}
