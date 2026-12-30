package br.com.vanep.contract.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contract.enums.ContractViewer;
import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.enums.UserType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ContractViewerPolicyTest {

  @ParameterizedTest
  @CsvSource({
    "ADMIN, ADMIN_WITH_DIAGNOSTICS",
    "DRIVER, DRIVER",
    "CLIENT, CLIENT",
    "ASSISTANT, CLIENT"
  })
  void theUserTypeDecidesWhatTheCallerSees(UserType type, ContractViewer viewer) {
    assertThat(ContractViewerPolicy.resolve(CallerJwt.authenticationOf(type, "uid")))
        .isEqualTo(viewer);
  }
}
