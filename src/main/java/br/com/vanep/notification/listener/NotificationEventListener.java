package br.com.vanep.notification.listener;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.event.ContractTermEvent;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.event.ContractDocumentEvent;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.service.ContractNoticeService;
import br.com.vanep.contractsignature.service.ContractNoticeService.Notice;
import br.com.vanep.conversation.enums.ConversationParticipant;
import br.com.vanep.conversation.event.ConversationMessageSentEvent;
import br.com.vanep.conversation.repository.ConversationRepository;
import br.com.vanep.deadlinereminder.event.DeadlineApproachingEvent;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.event.DriverReviewEvent;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.service.NegotiationNoticeService;
import br.com.vanep.notification.service.NotificationService;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import br.com.vanep.shared.deeplink.Deeplinks;
import br.com.vanep.shared.text.PersonNames;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.model.UserModel;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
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
  private static final DateTimeFormatter DAY =
      DateTimeFormatter.ofPattern("dd/MM").withZone(TripService.SERVICE_ZONE);
  private static final String CONTRACT_STARTED_CLIENT_BODY =
      "notification.contract_started.client.body";
  private static final String CONTRACT_STARTED_DRIVER_BODY =
      "notification.contract_started.driver.body";
  private static final String CONTRACT_DOCUMENT_READY_WITHOUT_SIGNATURE =
      "notification.contract_document_ready.body_without_signature";

  private final NotificationService notifications;
  private final NegotiationNoticeService negotiationNotices;
  private final ConversationRepository conversations;
  private final DriverRepository drivers;
  private final ContractRepository contracts;
  private final ContractItemRepository contractItems;
  private final ContractDocumentRepository contractDocuments;
  private final ContractNoticeService contractNotices;
  private final SignatureDeadlinePolicy signatureDeadlines;
  private final MessageSource messages;
  private final Deeplinks deeplinks;
  private final Clock clock;
  private final LocalTime startNoticeTime;

  public NotificationEventListener(
      NotificationService notifications,
      NegotiationNoticeService negotiationNotices,
      ConversationRepository conversations,
      DriverRepository drivers,
      ContractRepository contracts,
      ContractItemRepository contractItems,
      ContractDocumentRepository contractDocuments,
      ContractNoticeService contractNotices,
      SignatureDeadlinePolicy signatureDeadlines,
      MessageSource messages,
      Deeplinks deeplinks,
      Clock clock,
      @Value("${vanep.contract-term.start-notice-time}") LocalTime startNoticeTime) {
    this.notifications = notifications;
    this.negotiationNotices = negotiationNotices;
    this.conversations = conversations;
    this.drivers = drivers;
    this.contracts = contracts;
    this.contractItems = contractItems;
    this.contractDocuments = contractDocuments;
    this.contractNotices = contractNotices;
    this.signatureDeadlines = signatureDeadlines;
    this.messages = messages;
    this.deeplinks = deeplinks;
    this.clock = clock;
    this.startNoticeTime = startNoticeTime;
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyMessageSent(ConversationMessageSentEvent event) {
    conversations
        .findByToken(event.conversationToken())
        .ifPresentOrElse(
            conversation -> {
              boolean fromClient = event.message().sender() == ConversationParticipant.CLIENT;
              String senderName =
                  fromClient
                      ? conversation.getClient().getUser().getName()
                      : conversation.getDriver().getDisplayName();
              UserModel recipient =
                  fromClient
                      ? conversation.getDriver().getUser()
                      : conversation.getClient().getUser();
              sendWithBodyArgs(
                  recipient,
                  NotificationType.CHAT_MESSAGE,
                  Map.of(
                      "conversationToken",
                      event.conversationToken(),
                      "counterpartName",
                      senderName,
                      Deeplinks.DATA_KEY,
                      deeplinks.conversation(event.conversationToken())),
                  senderName);
            },
            () -> logSkipped("conversation", event.conversationToken()));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyServiceRequestSent(ServiceRequestEvent.Sent event) {
    deliverNegotiation(
        "service request sent",
        event.requestToken(),
        () -> negotiationNotices.writeServiceRequestSent(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyServiceRequestDeclined(ServiceRequestEvent.Declined event) {
    deliverNegotiation(
        "service request declined",
        event.requestToken(),
        () -> negotiationNotices.writeServiceRequestDeclined(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalSent(ProposalEvent.Sent event) {
    deliverNegotiation(
        "proposal sent", event.proposalToken(), () -> negotiationNotices.writeProposalSent(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalAdjustmentRequested(ProposalEvent.AdjustmentRequested event) {
    deliverNegotiation(
        "proposal adjustment requested",
        event.proposalToken(),
        () -> negotiationNotices.writeProposalAdjustmentRequested(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalAccepted(ProposalEvent.Accepted event) {
    deliverNegotiation(
        "proposal accepted",
        event.proposalToken(),
        () -> negotiationNotices.writeProposalAccepted(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalDeclined(ProposalEvent.Declined event) {
    deliverNegotiation(
        "proposal declined",
        event.proposalToken(),
        () -> negotiationNotices.writeProposalDeclined(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalWithdrawn(ProposalEvent.Withdrawn event) {
    deliverNegotiation(
        "proposal withdrawn",
        event.proposalToken(),
        () -> negotiationNotices.writeProposalWithdrawn(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyProposalKept(ProposalEvent.KeptCurrent event) {
    deliverNegotiation(
        "proposal kept", event.proposalToken(), () -> negotiationNotices.writeProposalKept(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyServiceRequestWithdrawn(ServiceRequestEvent.RetiredForCompetingContract event) {
    deliverNegotiation(
        "service request withdrawn",
        event.requestToken(),
        () -> negotiationNotices.writeServiceRequestWithdrawn(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyDeadlineApproaching(DeadlineApproachingEvent event) {
    deliverNegotiation(
        "deadline approaching",
        event.itemToken(),
        () -> negotiationNotices.writeDeadlineApproaching(event));
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void notifyContractStarted(ContractTermEvent.Started event) {
    contracts
        .findByToken(event.contractToken())
        .ifPresentOrElse(
            this::sendContractStarted, () -> logSkipped("contract", event.contractToken()));
  }

  void sendContractStarted(ContractModel contract) {
    UserModel client;
    UserModel driver;
    String title;
    String clientBody;
    String driverBody;
    Map<String, String> data;
    Instant pushAt;
    try {
      List<String> students =
          contractItems.findDependentNamesByContractIdIn(List.of(contract.getId())).stream()
              .map(row -> row.name())
              .filter(name -> name != null && !name.isBlank())
              .map(PersonNames::findFirstName)
              .toList();
      if (students.isEmpty()) {
        logSkipped("contract items", contract.getToken());
        return;
      }
      String studentNames = PersonNames.join(students);
      client = contract.getClientDriver().getClient().getUser();
      driver = contract.getClientDriver().getDriver().getUser();
      String driverDisplayName = contract.getClientDriver().getDriver().getDisplayName();
      title = messages.getMessage(NotificationType.CONTRACT_STARTED.titleKey(), null, PT_BR);
      clientBody =
          messages.getMessage(
              CONTRACT_STARTED_CLIENT_BODY, new Object[] {studentNames, driverDisplayName}, PT_BR);
      driverBody =
          messages.getMessage(
              CONTRACT_STARTED_DRIVER_BODY, new Object[] {studentNames, client.getName()}, PT_BR);
      data = contractData(contract.getToken());
      pushAt =
          contract
              .getStartsOn()
              .atTime(startNoticeTime)
              .atZone(TripService.SERVICE_ZONE)
              .toInstant();
    } catch (RuntimeException failure) {
      log.error("Could not format contract started notice for {}.", contract.getToken(), failure);
      return;
    }
    notifications.notifyUser(
        client.getId(), NotificationType.CONTRACT_STARTED, title, clientBody, data, pushAt);
    notifications.notifyUser(
        driver.getId(), NotificationType.CONTRACT_STARTED, title, driverBody, data, pushAt);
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
                        document -> sendContractDocumentReady(contract, document),
                        () -> logSkipped("contract document", event.contractToken())),
            () -> logSkipped("contract", event.contractToken()));
  }

  void sendContractDocumentReady(ContractModel contract, ContractDocumentModel document) {
    UserModel client;
    String title;
    String body;
    Map<String, String> data;
    NotificationType type = NotificationType.CONTRACT_DOCUMENT_READY;
    try {
      client = contract.getClientDriver().getClient().getUser();
      title = messages.getMessage(type.titleKey(), null, PT_BR);
      body =
          document.isSendingRequested()
              ? messages.getMessage(
                  type.bodyKey(),
                  new Object[] {DAY.format(signatureDeadlines.findDeadlineFrom(clock.instant()))},
                  PT_BR)
              : messages.getMessage(CONTRACT_DOCUMENT_READY_WITHOUT_SIGNATURE, null, PT_BR);
      data = contractData(contract.getToken());
    } catch (RuntimeException failure) {
      log.error(
          "Could not format contract document ready notice for {}.", contract.getToken(), failure);
      return;
    }
    notifications.notifyUser(client.getId(), type, title, body, data);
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
          case DriverReviewEvent.Approved _ -> NotificationType.DRIVER_APPROVED;
          case DriverReviewEvent.Rejected _ -> NotificationType.DRIVER_REJECTED;
        };
    drivers
        .findByToken(event.driverToken())
        .ifPresentOrElse(
            driver ->
                send(driver.getUser(), type, Map.of(Deeplinks.DATA_KEY, deeplinks.driverStatus())),
            () -> logSkipped("driver", event.driverToken()));
  }

  void deliverNegotiation(
      String label, String token, Supplier<Optional<NegotiationNoticeService.Notice>> writer) {
    Optional<NegotiationNoticeService.Notice> notice;
    try {
      notice = writer.get();
    } catch (RuntimeException failure) {
      log.error("Could not format {} notice for {}.", label, token, failure);
      return;
    }
    notice.ifPresent(
        ready ->
            notifications.notifyUser(
                ready.recipientUserId(), ready.type(), ready.title(), ready.body(), ready.data()));
  }

  Map<String, String> contractData(String contractToken) {
    return Map.of(
        "contractToken", contractToken, Deeplinks.DATA_KEY, deeplinks.contract(contractToken));
  }

  void send(UserModel recipient, NotificationType type, Map<String, String> data) {
    notifications.notifyUser(
        recipient.getId(),
        type,
        messages.getMessage(type.titleKey(), null, PT_BR),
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
