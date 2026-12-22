package br.com.vanep.contract.service;

import br.com.vanep.contract.dto.ContractDependentNameDTO;
import br.com.vanep.contract.dto.ContractListItemDTO;
import br.com.vanep.contract.dto.ContractMeCountsResponseDTO;
import br.com.vanep.contract.enums.ContractMeGroup;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.mapper.ContractListItemMapper;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractMeFilter;
import br.com.vanep.contract.repository.ContractMeParty;
import br.com.vanep.contract.repository.ContractMeQueryRepository;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.service.ContractDocumentService;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractMeService {

  private final UserService users;
  private final ContractMeQueryRepository queries;
  private final ContractItemRepository items;
  private final ContractDocumentService documents;
  private final ContractListItemMapper mapper;

  public ContractMeService(
      UserService users,
      ContractMeQueryRepository queries,
      ContractItemRepository items,
      ContractDocumentService documents,
      ContractListItemMapper mapper) {
    this.users = users;
    this.queries = queries;
    this.items = items;
    this.documents = documents;
    this.mapper = mapper;
  }

  @Transactional(readOnly = true)
  public Page<ContractListItemDTO> findPage(
      String callerUid, ContractMeGroup group, @Nullable String text, Pageable pageable) {
    ContractMeParty party = requireParty(callerUid);
    Page<ContractModel> page = queries.findPage(new ContractMeFilter(party, group, text), pageable);
    if (page.isEmpty()) {
      return page.map(contract -> mapper.toListItem(contract, List.of(), null));
    }
    List<Long> contractIds = page.getContent().stream().map(ContractModel::getId).toList();
    Map<Long, List<String>> dependentNames = findDependentNames(contractIds);
    Map<Long, ContractDocumentModel> documentsByContract =
        documents.findByContractIdIn(contractIds);
    return page.map(
        contract ->
            mapper.toListItem(
                contract,
                dependentNames.getOrDefault(contract.getId(), List.of()),
                documentsByContract.get(contract.getId())));
  }

  @Transactional(readOnly = true)
  public ContractMeCountsResponseDTO count(String callerUid) {
    Map<ContractStatus, Long> totals = queries.countByStatus(requireParty(callerUid));
    return new ContractMeCountsResponseDTO(
        sum(totals, ContractMeGroup.PENDING),
        sum(totals, ContractMeGroup.ACTIVE),
        sum(totals, ContractMeGroup.CLOSED));
  }

  ContractMeParty requireParty(String callerUid) {
    UserModel caller = users.requireByToken(callerUid);
    if (caller.getType() != UserType.CLIENT && caller.getType() != UserType.DRIVER) {
      throw ApiProblemException.forbidden("contract.me.not_party_role");
    }
    return new ContractMeParty(caller.getType(), caller.getId());
  }

  Map<Long, List<String>> findDependentNames(List<Long> contractIds) {
    return items.findDependentNamesByContractIdIn(contractIds).stream()
        .collect(
            Collectors.groupingBy(
                ContractDependentNameDTO::contractId,
                Collectors.mapping(ContractDependentNameDTO::name, Collectors.toList())));
  }

  long sum(Map<ContractStatus, Long> totals, ContractMeGroup group) {
    return totals.entrySet().stream()
        .filter(entry -> group.contains(entry.getKey()))
        .mapToLong(Map.Entry::getValue)
        .sum();
  }
}
