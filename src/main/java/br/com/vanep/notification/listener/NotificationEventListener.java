package br.com.vanep.notification.listener;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.event.ContractDocumentEvent;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.service.ContractNoticeService;
import br.com.vanep.contractsignature.service.ContractNoticeService.Notice;
import br.com.vanep.conversation.enums.ConversationParticipant;
import br.com.vanep.conversation.event.ConversationMessageSentEvent;
import br.com.vanep.conversation.repository.ConversationRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.event.DriverReviewEvent;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.service.NotificationService;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.shared.deeplink.Deeplinks;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// BEFORE_COMMIT ties the notification and its push job to the business change, but an exception
// here rolls that change back: lookups never throw, a missing entity only skips the notification.
@Component
public class NotificationEventListener {

  private static final Logger log = LoggerFactory.getLogger(NotificationEventListener.class);

  // Notifications are rendered once and stored as sent; they are always pt-BR.
  private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

  private final NotificationService notifications;
  private final UserRepository users;
  private final ConversationRepository conversations;
  private final DriverRepository drivers;
  private final ContractRepository contracts;
  private final ContractDocumentRepository contractDocuments;
  private final ContractNoticeService contractNotices;
  private final MessageSource messages;
  private final Deeplinks deeplinks;

  public NotificationEventListener(
      NotificationService notifications,
      UserRepository users,
      ConversationRepository conversations,
      DriverRepository drivers,
      ContractRepository contracts,
      ContractDocumentRepository contractDocuments,
      ContractNoticeService contractNotices,
      MessageSource messages,
      Deeplinks deeplinks) {
    this.notifications = notifications;
    this.users = users;
    this.conversations = conversations;
    this.drivers = drivers;
    this.contracts = contracts;
    this.contractDocuments = contractDocuments;
    this.contractNotices = contractNotices;
    this.messages = messages;
    this.deeplinks = deeplinks;
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyMessageSent(ConversationMessageSentEvent event) {
    conversations
        .findByToken(event.conversationToken())
        .ifPresentOrElse(
            conversation -> {
              boolean fromClient = event.message().sender() == ConversationParticipant.CLIENT;
              UserModel sender =
                  fromClient
                      ? conversation.getClient().getUser()
                      : conversation.getDriver().getUser();
              UserModel recipient =
                  fromClient
                      ? conversation.getDriver().getUser()
                      : conversation.getClient().getUser();
              send(
                  recipient,
                  NotificationType.CHAT_MESSAGE,
                  Map.of(
                      "conversationToken",
                      event.conversationToken(),
                      "counterpartName",
                      sender.getName(),
                      Deeplinks.DATA_KEY,
                      deeplinks.conversation(event.conversationToken())),
                  sender.getName());
            },
            () -> logSkipped("conversation", event.conversationToken()));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalSent(ProposalEvent.Sent event) {
    send(event.clientUid(), NotificationType.PROPOSAL_RECEIVED, proposalData(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalAccepted(ProposalEvent.Accepted event) {
    send(
        event.driverUid(),
        NotificationType.PROPOSAL_ACCEPTED,
        Map.of(
            "proposalToken",
            event.proposalToken(),
            "contractToken",
            event.contractToken(),
            Deeplinks.DATA_KEY,
            deeplinks.contract(event.contractToken())));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalDeclined(ProposalEvent.Declined event) {
    send(event.driverUid(), NotificationType.PROPOSAL_DECLINED, proposalData(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalKept(ProposalEvent.KeptCurrent event) {
    send(event.clientUid(), NotificationType.PROPOSAL_KEPT, proposalData(event));
  }

  // Only notify when printing took longer than usual or recovered from a failure: in the normal
  // 1-2 s path the client is still on the contract screen.
  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyContractDocumentReady(ContractDocumentEvent.Ready event) {
    if (!event.recoveredFromFailure() && !event.late()) {
      return;
    }
    contracts
        .findByToken(event.contractToken())
        .filter(contract -> contract.getStatus() == ContractStatus.AWAITING_SIGNATURES)
        .ifPresentOrElse(
            contract ->
                contractDocuments
                    .findByContractId(contract.getId())
                    .ifPresentOrElse(
                        document ->
                            sendWithBodyArgs(
                                contract.getClientDriver().getClient().getUser(),
                                NotificationType.CONTRACT_DOCUMENT_READY,
                                contractData(event.contractToken()),
                                document.getTermsSnapshot().driver().name()),
                        () -> logSkipped("contract document", event.contractToken())),
            () -> logSkipped("contract", event.contractToken()));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyContractSignature(ContractSignatureEvent event) {
    List<Notice> notices;
    try {
      notices = contractNotices.write(event);
    } catch (RuntimeException failure) {
      log.error(
          "Could not format contract signature notice for {}.", event.contractToken(), failure);
      return;
    }
    Map<String, String> data = contractData(event.contractToken());
    for (Notice notice : notices) {
      notifications.notifyUser(
          notice.recipient().getId(), notice.type(), notice.title(), notice.body(), data);
    }
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyDriverReviewed(DriverReviewEvent event) {
    NotificationType type =
        switch (event) {
          case DriverReviewEvent.Approved approved -> NotificationType.DRIVER_APPROVED;
          case DriverReviewEvent.Rejected rejected -> NotificationType.DRIVER_REJECTED;
        };
    drivers
        .findByToken(event.driverToken())
        .ifPresentOrElse(
            driver ->
                send(driver.getUser(), type, Map.of(Deeplinks.DATA_KEY, deeplinks.driverStatus())),
            () -> logSkipped("driver", event.driverToken()));
  }

  Map<String, String> proposalData(ProposalEvent event) {
    return Map.of(
        "proposalToken",
        event.proposalToken(),
        Deeplinks.DATA_KEY,
        deeplinks.proposal(event.proposalToken()));
  }

  Map<String, String> contractData(String contractToken) {
    return Map.of(
        "contractToken", contractToken, Deeplinks.DATA_KEY, deeplinks.contract(contractToken));
  }

  void send(String recipientUid, NotificationType type, Map<String, String> data) {
    users
        .findByToken(recipientUid)
        .ifPresentOrElse(
            recipient -> send(recipient, type, data), () -> logSkipped("user", recipientUid));
  }

  void send(
      UserModel recipient, NotificationType type, Map<String, String> data, Object... titleArgs) {
    notifications.notifyUser(
        recipient.getId(),
        type,
        messages.getMessage(type.titleKey(), titleArgs, PT_BR),
        messages.getMessage(type.bodyKey(), null, PT_BR),
        data);
  }

  void sendWithBodyArgs(
      UserModel recipient, NotificationType type, Map<String, String> data, Object... bodyArgs) {
    notifications.notifyUser(
        recipient.getId(),
        type,
        messages.getMessage(type.titleKey(), null, PT_BR),
        messages.getMessage(type.bodyKey(), bodyArgs, PT_BR),
        data);
  }

  static void logSkipped(String entity, String token) {
    log.warn("No notification sent: {} {} not found.", entity, token);
  }
}
