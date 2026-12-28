package br.com.vanep.contractsignature.service;

import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.enums.ContractViewer;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractsignature.dto.ContractRefusalRequestDTO;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.enums.UserType;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ContractRefusalService {

  private final ContractRepository contracts;
  private final ContractService contractService;
  private final ContractDocumentRepository documents;
  private final ContractSignatureReconciler reconciler;
  private final ContractCancellationService cancellations;
  private final TransactionTemplate transactions;
  private final boolean enabled;

  public ContractRefusalService(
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

  // Not one transaction: what the provider tells stays recorded even when the refusal is denied.
  public ContractResponseDTO refuse(
      String contractToken, @Nullable String callerUid, ContractRefusalRequestDTO request) {
    ContractModel contract = requireContract(contractToken);
    UserType role = findRole(contract, callerUid);
    ensureValidReason(request, role);
    ensureAwaitingSignatures(contract);
    ContractDocumentModel document =
        documents
            .findByContractId(contract.getId())
            .orElseThrow(() -> ApiProblemException.notFound("contract.document.not_found"));
    // Turning signing off stops new sendings only: a contract already sent can still be refused.
    if (!enabled && !document.isSent()) {
      throw ApiProblemException.conflict("contract.signature.disabled");
    }
    ensureNotSigned(document, role);
    reconcile(contractToken, document);

    transactions.executeWithoutResult(status -> refuse(contractToken, role, request));
    return contractService.findByToken(
        contractToken, role == UserType.CLIENT ? ContractViewer.CLIENT : ContractViewer.DRIVER);
  }

  void refuse(String contractToken, UserType role, ContractRefusalRequestDTO request) {
    ContractDocumentModel document = documents.lockByContractToken(contractToken).orElseThrow();
    ensureNotSigned(document, role);
    ensureAwaitingSignatures(requireContract(contractToken));
    cancellations.cancel(
        document,
        role == UserType.CLIENT
            ? ContractCancelReason.CLIENT_REFUSED
            : ContractCancelReason.DRIVER_REFUSED,
        request.reason(),
        request.reason() == ContractRefusalReason.OTHER ? request.note().strip() : null);
  }

  // A wrong key makes every document look missing, so a party never cancels because of it.
  void reconcile(String contractToken, ContractDocumentModel document) {
    switch (reconciler.reconcileForRequest(contractToken, document)) {
      case DOCUMENT_MISSING ->
          throw ApiProblemException.serviceUnavailable("contract.signature.provider_unavailable");
      case LOST_DOCUMENT_SIGNED ->
          throw ApiProblemException.conflict("contract.refusal.already_signed");
      case UP_TO_DATE -> {}
    }
  }

  UserType findRole(ContractModel contract, @Nullable String callerUid) {
    return contract.getClientDriver().getClient().getUser().getToken().equals(callerUid)
        ? UserType.CLIENT
        : UserType.DRIVER;
  }

  void ensureValidReason(ContractRefusalRequestDTO request, UserType role) {
    if (!request.reason().isAllowedFor(role)) {
      throw ApiProblemException.unprocessable("contract.refusal.reason_not_allowed");
    }
    if (request.reason() == ContractRefusalReason.OTHER
        && (request.note() == null || request.note().isBlank())) {
      throw ApiProblemException.unprocessable("contract.refusal.note_required");
    }
  }

  void ensureAwaitingSignatures(ContractModel contract) {
    if (contract.getStatus() != ContractStatus.AWAITING_SIGNATURES) {
      throw ApiProblemException.conflict("contract.signature.not_awaiting");
    }
  }

  void ensureNotSigned(ContractDocumentModel document, UserType role) {
    Instant signedAt =
        role == UserType.CLIENT
            ? document.getSignatureClientSignedAt()
            : document.getSignatureDriverSignedAt();
    if (signedAt != null) {
      throw ApiProblemException.conflict("contract.refusal.already_signed");
    }
  }

  ContractModel requireContract(String contractToken) {
    return contracts
        .findByToken(contractToken)
        .orElseThrow(() -> ApiProblemException.notFound("contract.not_found"));
  }
}
