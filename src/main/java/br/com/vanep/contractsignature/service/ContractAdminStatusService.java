package br.com.vanep.contractsignature.service;

import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractsignature.enums.ReconciliationResult;
import br.com.vanep.shared.error.ApiProblemException;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

// What an admin changes by hand, where a generated contract answers to its signatures.
@Service
public class ContractAdminStatusService {

  private final ContractRepository contracts;
  private final ContractService contractService;
  private final ContractDocumentRepository documents;
  private final ContractSignatureReconciler reconciler;
  private final ContractCancellationService cancellations;
  private final TransactionTemplate transactions;
  private final boolean enabled;

  public ContractAdminStatusService(
      ContractRepository contracts,
      ContractService contractService,
      ContractDocumentRepository documents,
      ContractSignatureReconciler reconciler,
      ContractCancellationService cancellations,
      TransactionTemplate transactions,
      @Value("${vanep.signature.enabled}") boolean enabled) {
    this.contracts = contracts;
    this.contractService = contractService;
    this.documents = documents;
    this.reconciler = reconciler;
    this.cancellations = cancellations;
    this.transactions = transactions;
    this.enabled = enabled;
  }

  public ContractResponseDTO update(String contractToken, ContractUpdateRequestDTO request) {
    return update(contractToken, request, false);
  }

  public ContractResponseDTO update(
      String contractToken, ContractUpdateRequestDTO request, boolean showAdminDetails) {
    ContractStatus target = request.status().orElse(null);
    Optional<ContractDocumentModel> document = findSignatureDocument(contractToken);
    if (target == ContractStatus.SIGNED && document.isPresent()) {
      throw ApiProblemException.conflict("contract.signature.required");
    }
    if (target == ContractStatus.CANCELLED && document.isPresent()) {
      cancel(contractToken, document.get());
      return contractService.findByToken(contractToken, showAdminDetails);
    }
    return contractService.update(contractToken, request, showAdminDetails);
  }

  // The lock waits for a sending in progress, which may be creating the provider document.
  @Transactional
  public void delete(String contractToken) {
    boolean sendingRequested =
        documents
            .lockByContractToken(contractToken)
            .filter(document -> document.isSendingRequested())
            .isPresent();
    if (sendingRequested && isAwaitingSignatures(contractToken)) {
      throw ApiProblemException.conflict("contract.signature.cancel_first");
    }
    contractService.delete(contractToken);
  }

  // Not one transaction: what the provider tells stays recorded even when the cancellation is
  // denied.
  void cancel(String contractToken, ContractDocumentModel document) {
    boolean awaitingSignatures = isAwaitingSignatures(contractToken);
    ReconciliationResult result =
        awaitingSignatures
            ? reconciler.reconcileForRequest(contractToken, document)
            : ReconciliationResult.UP_TO_DATE;
    if (result == ReconciliationResult.LOST_DOCUMENT_SIGNED) {
      throw ApiProblemException.conflict("contract.signature.already_signed");
    }
    boolean signaturesCount = awaitingSignatures && result != ReconciliationResult.DOCUMENT_MISSING;
    transactions.executeWithoutResult(status -> cancel(contractToken, signaturesCount));
  }

  void cancel(String contractToken, boolean signaturesCount) {
    ContractDocumentModel document = documents.lockByContractToken(contractToken).orElseThrow();
    if (signaturesCount && document.getSignatureDriverSignedAt() != null) {
      throw ApiProblemException.conflict("contract.signature.already_signed");
    }
    cancellations.cancel(document, ContractCancelReason.ADMIN_CANCELLED, null, null);
  }

  boolean isAwaitingSignatures(String contractToken) {
    return contracts
        .findByToken(contractToken)
        .filter(contract -> contract.getStatus() == ContractStatus.AWAITING_SIGNATURES)
        .isPresent();
  }

  // A contract answers to its signatures when signing is on, or when it was sent before signing was
  // turned off: the switch stops new sendings only.
  Optional<ContractDocumentModel> findSignatureDocument(String contractToken) {
    return contracts
        .findByToken(contractToken)
        .map(ContractModel::getId)
        .flatMap(contractId -> documents.findByContractId(contractId))
        .filter(document -> enabled || document.isSendingRequested());
  }
}
