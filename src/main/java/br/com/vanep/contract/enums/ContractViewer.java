package br.com.vanep.contract.enums;

public enum ContractViewer {
  CLIENT,
  DRIVER,
  ADMIN,
  ADMIN_WITH_DIAGNOSTICS;

  public boolean seesVehicle(ContractStatus status) {
    return this != CLIENT || isRevealedToTheParties(status);
  }

  public boolean seesClientPhone(ContractStatus status) {
    return switch (this) {
      case CLIENT -> false;
      case DRIVER -> isRevealedToTheParties(status);
      case ADMIN, ADMIN_WITH_DIAGNOSTICS -> true;
    };
  }

  public boolean seesDiagnostics() {
    return this == ADMIN_WITH_DIAGNOSTICS;
  }

  private static boolean isRevealedToTheParties(ContractStatus status) {
    return status != ContractStatus.AWAITING_SIGNATURES && status != ContractStatus.CANCELLED;
  }
}
