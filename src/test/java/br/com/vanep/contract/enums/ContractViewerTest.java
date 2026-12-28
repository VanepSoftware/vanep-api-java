package br.com.vanep.contract.enums;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ContractViewerTest {

  private static final Set<ContractStatus> HIDDEN_FROM_THE_PARTIES =
      EnumSet.of(ContractStatus.AWAITING_SIGNATURES, ContractStatus.CANCELLED);

  @ParameterizedTest
  @EnumSource(ContractStatus.class)
  void thePartiesSeeEachOthersDataOnlyInAContractSignedByBothAndNotCancelled(
      ContractStatus status) {
    boolean revealed = !HIDDEN_FROM_THE_PARTIES.contains(status);

    assertThat(ContractViewer.CLIENT.seesVehicle(status)).isEqualTo(revealed);
    assertThat(ContractViewer.CLIENT.seesClientPhone(status)).isFalse();
    assertThat(ContractViewer.DRIVER.seesVehicle(status)).isTrue();
    assertThat(ContractViewer.DRIVER.seesClientPhone(status)).isEqualTo(revealed);
  }

  @ParameterizedTest
  @EnumSource(ContractStatus.class)
  void theAdministratorSeesTheVehicleAndThePhoneInEveryStatus(ContractStatus status) {
    for (ContractViewer admin :
        EnumSet.of(ContractViewer.ADMIN, ContractViewer.ADMIN_WITH_DIAGNOSTICS)) {
      assertThat(admin.seesVehicle(status)).isTrue();
      assertThat(admin.seesClientPhone(status)).isTrue();
    }
  }

  @Test
  void onlyTheAdministratorWithDiagnosticsSeesThem() {
    assertThat(EnumSet.allOf(ContractViewer.class))
        .filteredOn(ContractViewer::seesDiagnostics)
        .containsExactly(ContractViewer.ADMIN_WITH_DIAGNOSTICS);
  }
}
