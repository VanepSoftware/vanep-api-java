package br.com.vanep.clientlookup.mapper;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientlookup.dto.ClientSummaryDependentDTO;
import br.com.vanep.clientlookup.dto.ClientSummaryResponseDTO;
import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.dependent.model.DependentModel;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class ClientLookupMapper {

  public ClientSummaryResponseDTO toSummary(
      ClientModel client,
      List<DependentModel> dependents,
      @Nullable AddressResponseDTO address,
      ClientContractState contractState) {
    return new ClientSummaryResponseDTO(
        client.getToken(),
        client.getUser().getName(),
        client.getUser().getEmail(),
        dependents.stream()
            .map(
                dependent -> new ClientSummaryDependentDTO(dependent.getName(), dependent.isSelf()))
            .toList(),
        address == null ? null : address.cityName(),
        address == null ? null : address.stateUf(),
        contractState,
        client.getCreatedAt());
  }
}
