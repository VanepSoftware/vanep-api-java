package br.com.vanep.contract.service;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.dto.ContractGenerationRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.service.ContractDocumentService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.shared.error.ApiProblemException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractGenerationService {

  private final ContractService contractService;
  private final ContractRepository contracts;
  private final ClientDriverRepository links;
  private final DependentRepository dependents;
  private final ContractDocumentService documents;

  public ContractGenerationService(
      ContractService contractService,
      ContractRepository contracts,
      ClientDriverRepository links,
      DependentRepository dependents,
      ContractDocumentService documents) {
    this.contractService = contractService;
    this.contracts = contracts;
    this.links = links;
    this.dependents = dependents;
    this.documents = documents;
  }

  // Runs inside the acceptance: a failure here rolls the proposal back to SENT (D1 and D3).
  @Transactional(propagation = Propagation.MANDATORY)
  public ContractModel generate(ContractGenerationRequestDTO request) {
    ClientDriverModel link =
        links
            .lockByToken(request.clientDriverToken())
            .orElseThrow(() -> new IllegalStateException("The accepted proposal has no link"));
    contractService.ensureLinkCanBeContracted(link);
    contractService.ensureValidTerms(
        request.startsOn(), request.endsOn(), request.totalAmount(), request.installments());

    ContractModel contract = newContract(link, request);
    Map<Long, DependentModel> locked = lockDependents(request.items());
    for (ContractGenerationRequestDTO.Item requested : request.items()) {
      ContractItemModel item =
          contractService.buildItem(
              link, Objects.requireNonNull(locked.get(requested.dependentId())), requested.slots());
      if (contractService.collidesWithSignedContract(item, request.startsOn(), request.endsOn())) {
        throw ApiProblemException.conflict("proposal.accept.slot_taken");
      }
      contract.addItem(item);
    }

    ContractModel saved = contracts.saveAndFlush(contract);
    contractService.recomputeLinkStatus(link);
    documents.createPending(saved, request);
    return saved;
  }

  ContractModel newContract(ClientDriverModel link, ContractGenerationRequestDTO request) {
    ContractModel contract = new ContractModel();
    contract.setClientDriver(link);
    contract.setStatus(ContractStatus.AWAITING_SIGNATURES);
    contract.setStartsOn(request.startsOn());
    contract.setEndsOn(request.endsOn());
    contract.setTotalAmount(request.totalAmount());
    contract.setInstallments(request.installments());
    contract.setDueDay(request.dueDay());
    contract.setVehicleId(request.vehicleId());
    contract.setDigitalSignature(request.digitalSignature());
    return contract;
  }

  Map<Long, DependentModel> lockDependents(List<ContractGenerationRequestDTO.Item> items) {
    List<Long> ids = items.stream().map(item -> item.dependentId()).toList();
    Map<Long, DependentModel> locked =
        dependents.lockByIdIn(ids).stream()
            .collect(Collectors.toMap(dependent -> dependent.getId(), dependent -> dependent));
    if (!locked.keySet().containsAll(ids)) {
      throw new IllegalStateException("A dependent of the accepted proposal is gone");
    }
    return locked;
  }
}
