package br.com.vanep.clientlookup.service;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.service.AddressService;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientlookup.dto.ClientSearchRequestDTO;
import br.com.vanep.clientlookup.dto.ClientSummaryResponseDTO;
import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.clientlookup.mapper.ClientLookupMapper;
import br.com.vanep.clientlookup.repository.ClientSearchFilter;
import br.com.vanep.clientlookup.repository.ClientSearchQueryRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PagedModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientLookupService {

  private final ClientSearchQueryRepository searches;
  private final DependentRepository dependents;
  private final ContractRepository contracts;
  private final AddressService addressService;
  private final ClientLookupMapper mapper;

  public ClientLookupService(
      ClientSearchQueryRepository searches,
      DependentRepository dependents,
      ContractRepository contracts,
      AddressService addressService,
      ClientLookupMapper mapper) {
    this.searches = searches;
    this.dependents = dependents;
    this.contracts = contracts;
    this.addressService = addressService;
    this.mapper = mapper;
  }

  @Transactional(readOnly = true)
  public PagedModel<ClientSummaryResponseDTO> search(ClientSearchRequestDTO request) {
    Page<ClientModel> page =
        searches.findPage(toFilter(request), PageRequest.of(request.page(), request.size()));
    List<Long> clientIds = page.getContent().stream().map(client -> client.getId()).toList();
    Map<Long, List<DependentModel>> dependentsByClient = findDependentsByClient(clientIds);
    Map<Long, Set<ContractStatus>> statusesByClient = findStatusesByClient(clientIds);
    Map<Long, AddressResponseDTO> addresses = findAddresses(page.getContent());
    return new PagedModel<>(
        page.map(
            client ->
                mapper.toSummary(
                    client,
                    dependentsByClient.getOrDefault(client.getId(), List.of()),
                    addressOf(client, addresses),
                    ClientContractState.deriveFrom(
                        statusesByClient.getOrDefault(client.getId(), Set.of())))));
  }

  ClientSearchFilter toFilter(ClientSearchRequestDTO request) {
    return new ClientSearchFilter(
        request.q(),
        request.contractStates() == null ? Set.of() : request.contractStates(),
        request.createdFrom());
  }

  Map<Long, List<DependentModel>> findDependentsByClient(List<Long> clientIds) {
    if (clientIds.isEmpty()) {
      return Map.of();
    }
    return dependents.findByClientIdInOrderById(clientIds).stream()
        .collect(Collectors.groupingBy(dependent -> dependent.getClientId()));
  }

  Map<Long, Set<ContractStatus>> findStatusesByClient(List<Long> clientIds) {
    if (clientIds.isEmpty()) {
      return Map.of();
    }
    return contracts.findStatusesByClientIdIn(clientIds).stream()
        .collect(
            Collectors.groupingBy(
                row -> row.clientId(),
                Collectors.mapping(row -> row.status(), Collectors.toSet())));
  }

  Map<Long, AddressResponseDTO> findAddresses(List<ClientModel> clients) {
    return addressService.toResponsesByIds(
        clients.stream()
            .map(client -> client.getUser().getAddressId())
            .filter(Objects::nonNull)
            .distinct()
            .toList());
  }

  @Nullable AddressResponseDTO addressOf(
      ClientModel client, Map<Long, AddressResponseDTO> addresses) {
    Long addressId = client.getUser().getAddressId();
    return addressId == null ? null : addresses.get(addressId);
  }
}
