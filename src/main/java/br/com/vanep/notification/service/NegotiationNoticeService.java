package br.com.vanep.notification.service;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.deadlinereminder.event.DeadlineApproachingEvent;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.proposal.model.ProposalAdjustmentModel;
import br.com.vanep.proposal.model.ProposalModel;
import br.com.vanep.proposal.repository.ProposalAdjustmentRepository;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.shared.deeplink.Deeplinks;
import br.com.vanep.shared.text.PersonNames;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.model.UserModel;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

@Service
public class NegotiationNoticeService {

  public record Notice(
      Long recipientUserId,
      NotificationType type,
      String title,
      String body,
      Map<String, String> data) {}

  private static final Logger log = LoggerFactory.getLogger(NegotiationNoticeService.class);
  private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
  private static final DateTimeFormatter DAY =
      DateTimeFormatter.ofPattern("dd/MM").withZone(TripService.SERVICE_ZONE);

  private final ProposalRepository proposals;
  private final ProposalAdjustmentRepository adjustments;
  private final ServiceRequestRepository serviceRequests;
  private final MessageSource messages;
  private final Deeplinks deeplinks;

  public NegotiationNoticeService(
      ProposalRepository proposals,
      ProposalAdjustmentRepository adjustments,
      ServiceRequestRepository serviceRequests,
      MessageSource messages,
      Deeplinks deeplinks) {
    this.proposals = proposals;
    this.adjustments = adjustments;
    this.serviceRequests = serviceRequests;
    this.messages = messages;
    this.deeplinks = deeplinks;
  }

  public Optional<Notice> writeServiceRequestSent(ServiceRequestEvent.Sent event) {
    return findServiceRequest(event.requestToken())
        .flatMap(
            request ->
                writeToDriverWithClientFirstName(
                    request.getClientDriver(),
                    event.driverUid(),
                    NotificationType.SERVICE_REQUEST_RECEIVED,
                    serviceRequestData(event.requestToken())));
  }

  public Optional<Notice> writeServiceRequestDeclined(ServiceRequestEvent.Declined event) {
    return findServiceRequest(event.requestToken())
        .flatMap(
            request ->
                writeToClient(
                    request.getClientDriver(),
                    event.clientUid(),
                    NotificationType.SERVICE_REQUEST_DECLINED,
                    serviceRequestData(event.requestToken())));
  }

  public Optional<Notice> writeProposalSent(ProposalEvent.Sent event) {
    return findProposal(event.proposalToken())
        .flatMap(
            proposal ->
                writeToClient(
                    proposal.getClientDriver(),
                    event.clientUid(),
                    NotificationType.PROPOSAL_RECEIVED,
                    proposalData(event.proposalToken())));
  }

  public Optional<Notice> writeProposalAdjustmentRequested(
      ProposalEvent.AdjustmentRequested event) {
    return findProposal(event.proposalToken())
        .flatMap(
            proposal -> {
              Optional<ProposalAdjustmentModel> latest =
                  adjustments.findTopByProposalIdOrderByCreatedAtDescIdDesc(proposal.getId());
              if (latest.isEmpty()) {
                logSkipped("proposal adjustment", event.proposalToken());
                return Optional.empty();
              }
              ClientDriverModel link = proposal.getClientDriver();
              String fieldLabel =
                  messages.getMessage(
                      "proposal.adjustment.field." + latest.get().getField().name(), null, PT_BR);
              return resolveRecipient(link.getDriver().getUser(), event.driverUid())
                  .map(
                      driver ->
                          notice(
                              driver,
                              NotificationType.PROPOSAL_ADJUSTMENT_REQUESTED,
                              proposalData(event.proposalToken()),
                              PersonNames.findFirstName(link.getClient().getUser().getName()),
                              fieldLabel));
            });
  }

  public Optional<Notice> writeProposalWithdrawn(ProposalEvent.Withdrawn event) {
    return findProposal(event.proposalToken())
        .flatMap(
            proposal ->
                writeToClient(
                    proposal.getClientDriver(),
                    event.clientUid(),
                    NotificationType.PROPOSAL_WITHDRAWN,
                    proposalData(event.proposalToken())));
  }

  public Optional<Notice> writeProposalAccepted(ProposalEvent.Accepted event) {
    return findProposal(event.proposalToken())
        .flatMap(
            proposal -> {
              ClientDriverModel link = proposal.getClientDriver();
              return resolveRecipient(link.getDriver().getUser(), event.driverUid())
                  .map(
                      driver ->
                          notice(
                              driver,
                              NotificationType.PROPOSAL_ACCEPTED,
                              Map.of(
                                  "proposalToken",
                                  event.proposalToken(),
                                  "contractToken",
                                  event.contractToken(),
                                  Deeplinks.DATA_KEY,
                                  deeplinks.contract(event.contractToken())),
                              link.getClient().getUser().getName()));
            });
  }

  public Optional<Notice> writeProposalDeclined(ProposalEvent.Declined event) {
    return findProposal(event.proposalToken())
        .flatMap(
            proposal ->
                writeToDriverWithClientFirstName(
                    proposal.getClientDriver(),
                    event.driverUid(),
                    NotificationType.PROPOSAL_DECLINED,
                    proposalData(event.proposalToken())));
  }

  public Optional<Notice> writeProposalKept(ProposalEvent.KeptCurrent event) {
    return findProposal(event.proposalToken())
        .flatMap(
            proposal ->
                writeToClient(
                    proposal.getClientDriver(),
                    event.clientUid(),
                    NotificationType.PROPOSAL_KEPT,
                    proposalData(event.proposalToken())));
  }

  public Optional<Notice> writeServiceRequestWithdrawn(
      ServiceRequestEvent.RetiredForCompetingContract event) {
    return findServiceRequest(event.requestToken())
        .flatMap(
            request ->
                writeToDriverWithClientFirstName(
                    request.getClientDriver(),
                    event.driverUid(),
                    NotificationType.SERVICE_REQUEST_WITHDRAWN,
                    serviceRequestData(event.requestToken())));
  }

  public Optional<Notice> writeDeadlineApproaching(DeadlineApproachingEvent event) {
    Map<String, String> data =
        switch (event.type()) {
          case SERVICE_REQUEST_EXPIRING -> serviceRequestData(event.itemToken());
          case PROPOSAL_EXPIRING, PROPOSAL_ADJUSTMENT_EXPIRING -> proposalData(event.itemToken());
          case CONTRACT_SIGNATURE_EXPIRING -> contractData(event.itemToken());
          default ->
              throw new IllegalArgumentException("Unsupported deadline type " + event.type());
        };
    return Optional.of(
        notice(
            event.recipientUserId(),
            event.type(),
            data,
            event.counterpartName(),
            DAY.format(event.deadline())));
  }

  Optional<Notice> writeToClient(
      ClientDriverModel link,
      String expectedClientUid,
      NotificationType type,
      Map<String, String> data) {
    return resolveRecipient(link.getClient().getUser(), expectedClientUid)
        .map(client -> notice(client, type, data, link.getDriver().getDisplayName()));
  }

  Optional<Notice> writeToDriverWithClientFirstName(
      ClientDriverModel link,
      String expectedDriverUid,
      NotificationType type,
      Map<String, String> data) {
    return resolveRecipient(link.getDriver().getUser(), expectedDriverUid)
        .map(
            driver ->
                notice(
                    driver,
                    type,
                    data,
                    PersonNames.findFirstName(link.getClient().getUser().getName())));
  }

  Optional<ProposalModel> findProposal(String token) {
    Optional<ProposalModel> found = proposals.findByToken(token);
    if (found.isEmpty()) {
      logSkipped("proposal", token);
    }
    return found;
  }

  Optional<ServiceRequestModel> findServiceRequest(String token) {
    Optional<ServiceRequestModel> found = serviceRequests.findByToken(token);
    if (found.isEmpty()) {
      logSkipped("service request", token);
    }
    return found;
  }

  Optional<Long> resolveRecipient(UserModel candidate, String expectedUid) {
    if (candidate == null
        || candidate.getId() == null
        || !Objects.equals(expectedUid, candidate.getToken())) {
      logSkipped("user", expectedUid);
      return Optional.empty();
    }
    return Optional.of(candidate.getId());
  }

  Notice notice(
      Long recipientUserId, NotificationType type, Map<String, String> data, Object... bodyArgs) {
    return new Notice(
        recipientUserId,
        type,
        messages.getMessage(type.titleKey(), null, PT_BR),
        messages.getMessage(type.bodyKey(), bodyArgs, PT_BR),
        data);
  }

  Map<String, String> proposalData(String proposalToken) {
    return Map.of(
        "proposalToken", proposalToken, Deeplinks.DATA_KEY, deeplinks.proposal(proposalToken));
  }

  Map<String, String> serviceRequestData(String requestToken) {
    return Map.of(
        "serviceRequestToken",
        requestToken,
        Deeplinks.DATA_KEY,
        deeplinks.serviceRequest(requestToken));
  }

  Map<String, String> contractData(String contractToken) {
    return Map.of(
        "contractToken", contractToken, Deeplinks.DATA_KEY, deeplinks.contract(contractToken));
  }

  static void logSkipped(String entity, String token) {
    log.warn("No notification sent: {} {} not found.", entity, token);
  }
}
