package br.com.vanep.contractsignature.event;

import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import org.jspecify.annotations.Nullable;

public sealed interface ContractSignatureEvent {

  String contractToken();

  record ClientSigned(String contractToken) implements ContractSignatureEvent {}

  record Signed(String contractToken) implements ContractSignatureEvent {}

  record Cancelled(
      String contractToken,
      ContractCancelReason reason,
      @Nullable ContractRefusalReason refusalReason)
      implements ContractSignatureEvent {}
}
