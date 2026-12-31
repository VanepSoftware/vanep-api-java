package br.com.vanep.clientlookup.service;

import br.com.vanep.address.service.AddressService;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.clientlookup.dto.ClientDetailsContractDTO;
import br.com.vanep.clientlookup.dto.ClientDetailsDependentDTO;
import br.com.vanep.clientlookup.dto.ClientDetailsDriverDTO;
import br.com.vanep.clientlookup.dto.ClientDetailsResponseDTO;
import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.clientlookup.mapper.ClientLookupMapper;
import br.com.vanep.contract.dto.ContractDependentDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.service.ContractDocumentService;
import br.com.vanep.contractreadiness.service.ContractReadinessService;
import br.com.vanep.dependent.dto.DependentResponseDTO;
import br.com.vanep.dependent.mapper.DependentMapper;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.model.DependentSchoolDayModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.dependent.service.DependentService;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.model.UserModel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientDetailsService {

  private static final Comparator<ClientDriverModel> NEWEST_LINK_FIRST =
      Comparator.comparing((ClientDriverModel link) -> link.getCreatedAt())
          .thenComparing(link -> link.getId())
          .reversed();

  private final ClientRepository clients;
  private final DependentRepository dependents;
  private final DependentSchoolDayRepository schoolDays;
  private final DependentService dependentService;
  private final DependentMapper dependentMapper;
  private final ContractRepository contracts;
  private final ContractItemRepository contractItems;
  private final ContractDocumentService contractDocuments;
  private final ClientDriverRepository links;
  private final ContractReadinessService readiness;
  private final AddressService addressService;
  private final ClientLookupMapper mapper;

  public ClientDetailsService(
      ClientRepository clients,
      DependentRepository dependents,
      DependentSchoolDayRepository schoolDays,
      DependentService dependentService,
      DependentMapper dependentMapper,
      ContractRepository contracts,
      ContractItemRepository contractItems,
      ContractDocumentService contractDocuments,
      ClientDriverRepository links,
      ContractReadinessService readiness,
      AddressService addressService,
      ClientLookupMapper mapper) {
    this.clients = clients;
    this.dependents = dependents;
    this.schoolDays = schoolDays;
    this.dependentService = dependentService;
    this.dependentMapper = dependentMapper;
    this.contracts = contracts;
    this.contractItems = contractItems;
    this.contractDocuments = contractDocuments;
    this.links = links;
    this.readiness = readiness;
    this.addressService = addressService;
    this.mapper = mapper;
  }

  @Transactional(readOnly = true)
  public ClientDetailsResponseDTO findDetails(String token) {
    ClientModel client =
        clients
            .findByToken(token)
            .orElseThrow(() -> ApiProblemException.notFound("client.profile.not_found"));
    UserModel user = client.getUser();
    List<DependentModel> clientDependents =
        dependents.findByClientIdInOrderById(List.of(client.getId()));
    List<DependentSchoolDayModel> days = findSchoolDays(clientDependents);
    List<ContractModel> clientContracts = contracts.findByClientId(client.getId());
    List<ContractDependentDTO> contractDependents = findContractDependents(clientContracts);
    return mapper.toDetails(
        client,
        addressService.toResponseOrNull(user.getAddressId()),
        readiness.findMissing(user, clientDependents, days),
        toDependents(
            clientDependents, days, statusesByDependent(clientContracts, contractDependents)),
        toContracts(clientContracts, contractDependents),
        findDrivers(user));
  }

  List<DependentSchoolDayModel> findSchoolDays(List<DependentModel> clientDependents) {
    return clientDependents.isEmpty()
        ? List.of()
        : schoolDays.findByDependentIdIn(
            clientDependents.stream().map(dependent -> dependent.getId()).toList());
  }

  List<ContractDependentDTO> findContractDependents(List<ContractModel> clientContracts) {
    return clientContracts.isEmpty()
        ? List.of()
        : contractItems.findDependentsByContractIdIn(
            clientContracts.stream().map(contract -> contract.getId()).toList());
  }

  Map<Long, Set<ContractStatus>> statusesByDependent(
      List<ContractModel> clientContracts, List<ContractDependentDTO> contractDependents) {
    Map<Long, ContractStatus> statusByContract =
        clientContracts.stream()
            .collect(
                Collectors.toMap(contract -> contract.getId(), contract -> contract.getStatus()));
    return contractDependents.stream()
        .collect(
            Collectors.groupingBy(
                row -> row.dependentId(),
                Collectors.mapping(
                    row -> statusByContract.get(row.contractId()), Collectors.toSet())));
  }

  List<ClientDetailsDependentDTO> toDependents(
      List<DependentModel> clientDependents,
      List<DependentSchoolDayModel> days,
      Map<Long, Set<ContractStatus>> statusesByDependent) {
    Map<Long, List<DependentSchoolDayModel>> daysByDependent =
        days.stream().collect(Collectors.groupingBy(day -> day.getDependentId()));
    List<DependentResponseDTO> responses = dependentService.toResponses(clientDependents);
    List<ClientDetailsDependentDTO> details = new ArrayList<>();
    for (int index = 0; index < clientDependents.size(); index++) {
      Long dependentId = clientDependents.get(index).getId();
      details.add(
          mapper.toDependentDetails(
              responses.get(index),
              dependentMapper.toSchoolDayResponses(
                  daysByDependent.getOrDefault(dependentId, List.of())),
              ClientContractState.deriveFrom(
                  statusesByDependent.getOrDefault(dependentId, Set.of()))));
    }
    return details;
  }

  List<ClientDetailsContractDTO> toContracts(
      List<ContractModel> clientContracts, List<ContractDependentDTO> contractDependents) {
    Map<Long, List<String>> namesByContract =
        contractDependents.stream()
            .filter(row -> Objects.nonNull(row.name()))
            .collect(
                Collectors.groupingBy(
                    row -> row.contractId(),
                    Collectors.mapping(row -> row.name(), Collectors.toList())));
    Map<Long, ContractDocumentModel> documents =
        contractDocuments.findByContractIdIn(
            clientContracts.stream().map(contract -> contract.getId()).toList());
    return clientContracts.stream()
        .map(
            contract ->
                mapper.toContractDetails(
                    contract,
                    namesByContract.getOrDefault(contract.getId(), List.of()),
                    documents.get(contract.getId())))
        .toList();
  }

  List<ClientDetailsDriverDTO> findDrivers(UserModel user) {
    return links.findByClientUserId(user.getId()).stream()
        .sorted(NEWEST_LINK_FIRST)
        .map(link -> mapper.toDriverDetails(link))
        .toList();
  }
}
