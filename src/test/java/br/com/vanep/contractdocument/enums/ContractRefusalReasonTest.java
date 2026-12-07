package br.com.vanep.contractdocument.enums;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.user.enums.UserType;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContractRefusalReasonTest {

  @Test
  void eachPartyHasItsOwnReasons() {
    assertThat(findReasonsOf(UserType.CLIENT))
        .containsExactlyInAnyOrder(
            ContractRefusalReason.FOUND_ANOTHER_TRANSPORT,
            ContractRefusalReason.NO_LONGER_NEEDED,
            ContractRefusalReason.DISAGREE_WITH_TERMS,
            ContractRefusalReason.WRONG_CONTRACT_DATA,
            ContractRefusalReason.OTHER);
    assertThat(findReasonsOf(UserType.DRIVER))
        .containsExactlyInAnyOrder(
            ContractRefusalReason.NO_SEATS,
            ContractRefusalReason.CANNOT_SERVE_ROUTE,
            ContractRefusalReason.WRONG_CONTRACT_DATA,
            ContractRefusalReason.OTHER);
    assertThat(findReasonsOf(UserType.ASSISTANT)).isEmpty();
    assertThat(findReasonsOf(UserType.ADMIN)).isEmpty();
  }

  private List<ContractRefusalReason> findReasonsOf(UserType role) {
    return Arrays.stream(ContractRefusalReason.values())
        .filter(reason -> reason.isAllowedFor(role))
        .toList();
  }
}
