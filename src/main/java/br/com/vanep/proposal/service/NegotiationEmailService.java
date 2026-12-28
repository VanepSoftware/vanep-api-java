package br.com.vanep.proposal.service;

import br.com.vanep.auth.mail.MailService;
import br.com.vanep.proposal.dto.ProposalAdjustmentSuggestionDTO;
import br.com.vanep.proposal.dto.ProposalResponseDTO;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.servicerequest.dto.ServiceRequestClientResponseDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDriverResponseDTO;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.shared.deeplink.Deeplinks;
import br.com.vanep.shared.text.PersonNames;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class NegotiationEmailService {

  private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm").withZone(TripService.SERVICE_ZONE);

  private final MailService mail;
  private final UserService users;
  private final ServiceRequestService requests;
  private final ProposalService proposals;
  private final MessageSource messages;
  private final Deeplinks deeplinks;

  public NegotiationEmailService(
      MailService mail,
      UserService users,
      ServiceRequestService requests,
      ProposalService proposals,
      MessageSource messages,
      Deeplinks deeplinks) {
    this.mail = mail;
    this.users = users;
    this.requests = requests;
    this.proposals = proposals;
    this.messages = messages;
    this.deeplinks = deeplinks;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void sendRequestSent(ServiceRequestEvent.Sent event) {
    ServiceRequestDriverResponseDTO request =
        requests.findForDriver(event.driverUid(), event.requestToken());
    Map<String, Object> variables = new HashMap<>();
    variables.put("clientFirstName", request.clientFirstName());
    variables.put(
        "dependents",
        PersonNames.join(request.items().stream().map(item -> item.dependentFirstName()).toList()));
    variables.put("desiredStartDate", DATE.format(request.desiredStartDate()));
    variables.put("expiresAt", DATE_TIME.format(request.expiresAt()));
    variables.put(Deeplinks.DATA_KEY, deeplinks.serviceRequest(event.requestToken()));
    send(
        event.driverUid(),
        "service_request.sent.email.subject",
        "email/service-request-sent",
        variables);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void sendRequestDeclined(ServiceRequestEvent.Declined event) {
    ServiceRequestClientResponseDTO request =
        requests.findForClient(event.clientUid(), event.requestToken());
    Map<String, Object> variables = new HashMap<>();
    variables.put("driverName", request.driverName());
    variables.put("reason", message("service_request.decline.reason." + request.declineReason()));
    variables.put("note", request.declineNote());
    variables.put(Deeplinks.DATA_KEY, deeplinks.serviceRequest(event.requestToken()));
    send(
        event.clientUid(),
        "service_request.declined.email.subject",
        "email/service-request-declined",
        variables);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void sendProposalSent(ProposalEvent.Sent event) {
    ProposalResponseDTO proposal =
        proposals.findForClient(event.clientUid(), event.proposalToken());
    ServiceRequestClientResponseDTO request =
        requests.findForClient(event.clientUid(), proposal.serviceRequestToken());
    Map<String, Object> variables = new HashMap<>();
    variables.put("driverName", request.driverName());
    variables.put("version", proposal.version());
    variables.put(
        "dependents",
        PersonNames.join(proposal.items().stream().map(item -> item.dependentName()).toList()));
    variables.put(
        "totalAmount", NumberFormat.getCurrencyInstance(PT_BR).format(proposal.totalAmount()));
    variables.put("installments", proposal.installments());
    variables.put("validUntil", DATE_TIME.format(proposal.validUntil()));
    variables.put(Deeplinks.DATA_KEY, deeplinks.proposal(event.proposalToken()));
    send(event.clientUid(), "proposal.sent.email.subject", "email/proposal-sent", variables);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void sendAdjustmentRequested(ProposalEvent.AdjustmentRequested event) {
    ProposalResponseDTO proposal =
        proposals.findForDriver(event.driverUid(), event.proposalToken());
    ProposalResponseDTO.Adjustment adjustment = proposal.adjustments().getLast();
    Map<String, Object> variables = driverVariables(event.driverUid(), proposal);
    variables.put("field", message("proposal.adjustment.field." + adjustment.field().name()));
    variables.put("suggestion", describeSuggestion(adjustment, proposal.items()));
    variables.put("note", adjustment.note());
    variables.put(Deeplinks.DATA_KEY, deeplinks.proposal(event.proposalToken()));
    send(
        event.driverUid(),
        "proposal.adjustment_requested.email.subject",
        "email/proposal-adjustment-requested",
        variables);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void sendProposalAccepted(ProposalEvent.Accepted event) {
    ProposalResponseDTO proposal =
        proposals.findForDriver(event.driverUid(), event.proposalToken());
    Map<String, Object> variables = driverVariables(event.driverUid(), proposal);
    variables.put(
        "dependents",
        PersonNames.join(
            proposal.items().stream().map(item -> item.dependentFirstName()).toList()));
    variables.put(Deeplinks.DATA_KEY, deeplinks.contract(event.contractToken()));
    send(
        event.driverUid(), "proposal.accepted.email.subject", "email/proposal-accepted", variables);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void sendProposalDeclined(ProposalEvent.Declined event) {
    ProposalResponseDTO proposal =
        proposals.findForDriver(event.driverUid(), event.proposalToken());
    Map<String, Object> variables = driverVariables(event.driverUid(), proposal);
    variables.put("reason", message("proposal.decline.reason." + proposal.declineReason()));
    variables.put("note", proposal.declineNote());
    variables.put(Deeplinks.DATA_KEY, deeplinks.proposal(event.proposalToken()));
    send(
        event.driverUid(), "proposal.declined.email.subject", "email/proposal-declined", variables);
  }

  @Nullable String describeSuggestion(
      ProposalResponseDTO.Adjustment adjustment, List<ProposalResponseDTO.Item> items) {
    ProposalAdjustmentSuggestionDTO suggestion = adjustment.suggestion();
    if (suggestion == null) {
      return null;
    }
    String key = "proposal.adjustment.suggestion." + adjustment.field();
    return switch (adjustment.field()) {
      case PRICE ->
          message(
              key, NumberFormat.getCurrencyInstance(PT_BR).format(suggestion.installmentAmount()));
      case INSTALLMENTS -> message(key, suggestion.installments());
      case PERIOD ->
          message(key, DATE.format(suggestion.startsOn()), DATE.format(suggestion.endsOn()));
      case SCHEDULE -> message(key, PersonNames.join(firstNamesOf(suggestion, items)));
      case OTHER -> null;
    };
  }

  List<@Nullable String> firstNamesOf(
      ProposalAdjustmentSuggestionDTO suggestion, List<ProposalResponseDTO.Item> items) {
    Set<@Nullable String> changed =
        Objects.requireNonNull(suggestion.students()).stream()
            .map(student -> student.dependentToken())
            .collect(Collectors.toSet());
    return items.stream()
        .filter(item -> changed.contains(item.dependentToken()))
        .map(item -> item.dependentFirstName())
        .toList();
  }

  Map<String, Object> driverVariables(String driverUid, ProposalResponseDTO proposal) {
    ServiceRequestDriverResponseDTO request =
        requests.findForDriver(driverUid, proposal.serviceRequestToken());
    Map<String, Object> variables = new HashMap<>();
    variables.put("clientFirstName", request.clientFirstName());
    variables.put("version", proposal.version());
    return variables;
  }

  void send(
      String recipientUid, String subjectKey, String template, Map<String, Object> variables) {
    UserModel recipient = users.requireByToken(recipientUid);
    variables.put("name", PersonNames.findFirstName(recipient.getName()));
    mail.send(recipient.getEmail(), message(subjectKey), template, variables);
  }

  String message(String key, @Nullable Object... args) {
    return messages.getMessage(key, args, LocaleContextHolder.getLocale());
  }
}
