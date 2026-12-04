package br.com.vanep.contractsignature.service;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contractsignature.dto.SignatureLinkResponseDTO;
import br.com.vanep.shared.error.ApiProblemException;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignatureLinkService {

  private final ContractRepository contracts;
  private final ContractDocumentRepository documents;
  private final SignatureDeadlinePolicy deadlines;
  private final boolean enabled;

  public SignatureLinkService(
      ContractRepository contracts,
      ContractDocumentRepository documents,
      SignatureDeadlinePolicy deadlines,
      @Value("${vanep.signature.enabled}") boolean enabled) {
    this.contracts = contracts;
    this.documents = documents;
    this.deadlines = deadlines;
    this.enabled = enabled;
  }

  // The caller is a party; only the other one has to wait. A contract sent before signing was
  // turned off keeps its link.
  @Transactional(readOnly = true)
  public SignatureLinkResponseDTO findLink(String contractToken, @Nullable String callerUid) {
    ContractModel contract =
        contracts
            .findByToken(contractToken)
            .orElseThrow(() -> ApiProblemException.notFound("contract.not_found"));
    if (contract.getStatus() != ContractStatus.AWAITING_SIGNATURES) {
      throw ApiProblemException.conflict("contract.signature.not_awaiting");
    }
    ContractDocumentModel document =
        documents
            .findByContractId(contract.getId())
            .orElseThrow(() -> ApiProblemException.conflict(notSentCode(null)));
    if (!document.isSent()) {
      throw ApiProblemException.conflict(notSentCode(document));
    }

    SignatureStatus status = SignatureStatus.deriveFrom(document, contract.getStatus());
    if (status == SignatureStatus.FINISHING) {
      throw ApiProblemException.conflict("contract.signature.already_signed");
    }
    boolean clientTurn = status == SignatureStatus.AWAITING_CLIENT;
    if (findWaitingUid(contract.getClientDriver(), clientTurn).equals(callerUid)) {
      throw ApiProblemException.conflict("contract.signature.not_your_turn");
    }
    return new SignatureLinkResponseDTO(
        clientTurn ? document.getSignatureClientUrl() : document.getSignatureDriverUrl(),
        Objects.requireNonNull(deadlines.findTurnDeadline(document, status)));
  }

  String notSentCode(@Nullable ContractDocumentModel document) {
    if (!enabled) {
      return "contract.signature.disabled";
    }
    return document != null && document.getSignatureSendFailedAt() != null
        ? "contract.signature.send_failed"
        : "contract.signature.not_sent";
  }

  String findWaitingUid(ClientDriverModel link, boolean clientTurn) {
    return clientTurn
        ? link.getDriver().getUser().getToken()
        : link.getClient().getUser().getToken();
  }
}
