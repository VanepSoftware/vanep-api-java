package br.com.vanep.conversation.realtime;

import br.com.vanep.contract.event.ContractTermEvent;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.event.ContractDocumentEvent;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import java.util.Map;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// Tells an open app that a request, proposal or contract changed, so it reads the screen again.
// The signal carries no data: what changed comes from the same endpoints, with their own checks.
@Component
public class NegotiationChangePublisher {

  public static final String CHANGES_QUEUE = "/queue/negotiation-changes";

  private final SimpMessagingTemplate messaging;
  private final ContractRepository contracts;

  public NegotiationChangePublisher(SimpMessagingTemplate messaging, ContractRepository contracts) {
    this.messaging = messaging;
    this.contracts = contracts;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void publishRequestChange(ServiceRequestEvent event) {
    publishTo(
        switch (event) {
          case ServiceRequestEvent.Sent sent -> sent.driverUid();
          case ServiceRequestEvent.Declined declined -> declined.clientUid();
          case ServiceRequestEvent.Withdrawn withdrawn -> withdrawn.driverUid();
          case ServiceRequestEvent.RetiredForCompetingContract retired -> retired.driverUid();
        });
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void publishProposalChange(ProposalEvent event) {
    publishTo(
        switch (event) {
          case ProposalEvent.Sent sent -> sent.clientUid();
          case ProposalEvent.AdjustmentRequested requested -> requested.driverUid();
          case ProposalEvent.Accepted accepted -> accepted.driverUid();
          case ProposalEvent.Declined declined -> declined.driverUid();
          case ProposalEvent.Withdrawn withdrawn -> withdrawn.clientUid();
          case ProposalEvent.KeptCurrent kept -> kept.clientUid();
        });
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void publishDocumentReady(ContractDocumentEvent.Ready event) {
    publishToParties(event.contractToken());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void publishSignatureChange(ContractSignatureEvent event) {
    publishToParties(event.contractToken());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void publishContractStarted(ContractTermEvent.Started event) {
    publishToParties(event.contractToken());
  }

  void publishToParties(String contractToken) {
    contracts
        .findByToken(contractToken)
        .ifPresent(
            contract -> {
              publishTo(contract.getClientDriver().getClient().getUser().getToken());
              publishTo(contract.getClientDriver().getDriver().getUser().getToken());
            });
  }

  void publishTo(String uid) {
    messaging.convertAndSendToUser(uid, CHANGES_QUEUE, Map.of());
  }
}
