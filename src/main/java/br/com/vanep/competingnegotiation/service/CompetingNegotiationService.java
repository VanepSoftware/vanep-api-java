package br.com.vanep.competingnegotiation.service;

import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractsignature.service.ContractCancellationService;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CompetingNegotiationService {

  private static final Set<ContractStatus> RETIRING_STATUSES =
      Set.of(ContractStatus.SIGNED, ContractStatus.ACTIVE);

  record CompetingTargets(List<RequestTarget> requests, List<String> contractTokens) {}

  record RequestTarget(Long id, String token, Long clientDriverId, String driverUid) {}

  private final ContractRepository contracts;
  private final ContractItemRepository contractItems;
  private final ContractDocumentRepository documents;
  private final ClientDriverRepository links;
  private final ServiceRequestRepository requests;
  private final ServiceRequestService serviceRequestService;
  private final ContractCancellationService cancellations;
  private final ContractService contractService;
  private final CompetingNegotiationPolicy policy;
  private final TransactionTemplate writeTransaction;
  private final TransactionTemplate readTransaction;

  public CompetingNegotiationService(
      ContractRepository contracts,
      ContractItemRepository contractItems,
      ContractDocumentRepository documents,
      ClientDriverRepository links,
      ServiceRequestRepository requests,
      ServiceRequestService serviceRequestService,
      ContractCancellationService cancellations,
      ContractService contractService,
      CompetingNegotiationPolicy policy,
      PlatformTransactionManager transactionManager) {
    this.contracts = contracts;
    this.contractItems = contractItems;
    this.documents = documents;
    this.links = links;
    this.requests = requests;
    this.serviceRequestService = serviceRequestService;
    this.cancellations = cancellations;
    this.contractService = contractService;
    this.policy = policy;
    this.writeTransaction = new TransactionTemplate(transactionManager);
    this.readTransaction = new TransactionTemplate(transactionManager);
    this.readTransaction.setReadOnly(true);
  }

  public void retireFor(String contractToken) {
    CompetingTargets targets = readTransaction.execute(status -> findTargets(contractToken));
    if (targets == null) {
      return;
    }
    for (RequestTarget request : targets.requests()) {
      writeTransaction.executeWithoutResult(
          status ->
              serviceRequestService.withdrawForCompetingContract(
                  request.id(), request.token(), request.clientDriverId(), request.driverUid()));
    }
    for (String competingContractToken : targets.contractTokens()) {
      writeTransaction.executeWithoutResult(
          status -> cancelCompetingContract(competingContractToken));
    }
  }

  CompetingTargets findTargets(String contractToken) {
    ContractModel signed = contracts.findByToken(contractToken).orElse(null);
    if (signed == null || !RETIRING_STATUSES.contains(signed.getStatus())) {
      return new CompetingTargets(List.of(), List.of());
    }
    List<ContractItemModel> signedItems = contractItems.findByContractIdIn(List.of(signed.getId()));
    List<Long> dependentIds =
        signedItems.stream().map(item -> item.getDependentId()).distinct().toList();
    if (dependentIds.isEmpty()) {
      return new CompetingTargets(List.of(), List.of());
    }

    List<ServiceRequestModel> candidateRequests =
        requests.findCompetingOpenRequests(
            ServiceRequestStatus.OPEN_STATUSES,
            signed.getClientDriver().getId(),
            signed.getEndsOn(),
            dependentIds);
    List<RequestTarget> competingRequests =
        policy.findCompetingRequests(signed, signedItems, candidateRequests).stream()
            .map(
                request ->
                    new RequestTarget(
                        request.getId(),
                        request.getToken(),
                        request.getClientDriver().getId(),
                        request.getClientDriver().getDriver().getUser().getToken()))
            .toList();

    List<ContractModel> candidateContracts =
        contracts.findCompetingAwaitingSignatureContracts(
            signed.getId(),
            signed.getClientDriver().getId(),
            signed.getStartsOn(),
            signed.getEndsOn(),
            dependentIds);
    List<String> competingContractTokens =
        policy.findCompetingContracts(signed, signedItems, candidateContracts).stream()
            .map(contract -> contract.getToken())
            .toList();

    return new CompetingTargets(competingRequests, competingContractTokens);
  }

  // Runs in its own transaction so the document lock reads fresh post-lock contract state instead
  // of any entity cached during candidate discovery.
  void cancelCompetingContract(String competingContractToken) {
    Optional<ContractDocumentModel> lockedDocument =
        documents.lockByContractToken(competingContractToken);
    if (lockedDocument.isPresent()) {
      ContractDocumentModel document = lockedDocument.get();
      ContractModel contract = contracts.findById(document.getContractId()).orElse(null);
      if (contract != null && contract.getStatus() == ContractStatus.AWAITING_SIGNATURES) {
        cancellations.cancel(document, ContractCancelReason.CONTRACTED_ELSEWHERE, null, null);
      }
      return;
    }
    // Legacy contract without a document: lock the link before reading the contract so a
    // concurrent signing on the same link finishes first and we read fresh post-lock status.
    contracts
        .findClientDriverTokenByToken(competingContractToken)
        .ifPresent(
            linkToken -> {
              links.lockByToken(linkToken);
              contracts
                  .findByToken(competingContractToken)
                  .filter(contract -> contract.getStatus() == ContractStatus.AWAITING_SIGNATURES)
                  .ifPresent(contract -> contractService.cancelBySignature(contract));
            });
  }
}
