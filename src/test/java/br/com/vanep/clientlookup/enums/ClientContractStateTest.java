package br.com.vanep.clientlookup.enums;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contract.enums.ContractStatus;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ClientContractStateTest {

  @Test
  void noContractIsNone() {
    assertThat(ClientContractState.deriveFrom(Set.of())).isEqualTo(ClientContractState.NONE);
  }

  @ParameterizedTest
  @EnumSource(
      value = ContractStatus.class,
      names = {"SIGNED", "ACTIVE", "SUSPENDED"})
  void signedContractWinsOverEveryOther(ContractStatus status) {
    assertThat(
            ClientContractState.deriveFrom(
                List.of(ContractStatus.CANCELLED, ContractStatus.AWAITING_SIGNATURES, status)))
        .isEqualTo(ClientContractState.CONTRACTED);
  }

  @Test
  void awaitingSignaturesWinsOverClosed() {
    assertThat(
            ClientContractState.deriveFrom(
                List.of(ContractStatus.ENDED, ContractStatus.AWAITING_SIGNATURES)))
        .isEqualTo(ClientContractState.SIGNING);
  }

  @ParameterizedTest
  @EnumSource(
      value = ContractStatus.class,
      names = {"ENDED", "TERMINATED", "CANCELLED", "SUPERSEDED"})
  void onlyClosedContractsIsEnded(ContractStatus status) {
    assertThat(ClientContractState.deriveFrom(Set.of(status))).isEqualTo(ClientContractState.ENDED);
  }
}
