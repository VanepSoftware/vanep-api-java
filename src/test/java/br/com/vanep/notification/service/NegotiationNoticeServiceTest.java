package br.com.vanep.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.deadlinereminder.event.DeadlineApproachingEvent;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.service.NegotiationNoticeService.Notice;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.proposal.model.ProposalAdjustmentModel;
import br.com.vanep.proposal.model.ProposalModel;
import br.com.vanep.proposal.repository.ProposalAdjustmentRepository;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.shared.deeplink.Deeplinks;
import br.com.vanep.user.model.UserModel;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;

@ExtendWith(MockitoExtension.class)
class NegotiationNoticeServiceTest {

  private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

  @Mock private ProposalRepository proposals;
  @Mock private ProposalAdjustmentRepository adjustments;
  @Mock private ServiceRequestRepository serviceRequests;

  private ResourceBundleMessageSource messages;
  private NegotiationNoticeService service;
  private UserModel maria;
  private UserModel carlos;
  private ClientDriverModel link;

  @BeforeEach
  void setUp() {
    messages = new ResourceBundleMessageSource();
    messages.setBasename("messages");
    messages.setDefaultEncoding("UTF-8");
    messages.setFallbackToSystemLocale(false);
    service =
        new NegotiationNoticeService(
            proposals,
            adjustments,
            serviceRequests,
            messages,
            new Deeplinks("https://www.vanep.com.br"));

    maria = user(1L, "maria-uid", "Maria Oliveira");
    carlos = user(2L, "carlos-uid", "Carlos Souza Legal");
    ClientModel client = new ClientModel();
    client.setUser(maria);
    DriverModel driver = new DriverModel();
    driver.setUser(carlos);
    driver.setDisplayName("Carlos Souza");
    link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
  }

  @Test
  void serviceRequestSentNotifiesDriverWithClientFirstName() {
    ServiceRequestModel request = serviceRequest("req-1");
    when(serviceRequests.findByToken("req-1")).thenReturn(Optional.of(request));

    assertThat(service.writeServiceRequestSent(new ServiceRequestEvent.Sent("req-1", "carlos-uid")))
        .contains(
            new Notice(
                2L,
                NotificationType.SERVICE_REQUEST_RECEIVED,
                "Novo pedido",
                "Maria",
                Map.of(
                    "serviceRequestToken",
                    "req-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/solicitacoes/req-1")));
  }

  @Test
  void serviceRequestDeclinedNotifiesClientWithDriverDisplayNameAndNoNote() {
    ServiceRequestModel request = serviceRequest("req-1");
    request.setDeclineNote("Private driver note");
    when(serviceRequests.findByToken("req-1")).thenReturn(Optional.of(request));

    assertThat(
            service.writeServiceRequestDeclined(
                new ServiceRequestEvent.Declined("req-1", "maria-uid")))
        .contains(
            new Notice(
                1L,
                NotificationType.SERVICE_REQUEST_DECLINED,
                "Pedido recusado",
                "Carlos Souza",
                Map.of(
                    "serviceRequestToken",
                    "req-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/solicitacoes/req-1")));
  }

  @Test
  void proposalAdjustmentRequestedNotifiesDriverWithClientFirstNameAndFieldLabel() {
    ProposalModel proposal = proposal("prop-1");
    proposal.setId(42L);
    ProposalAdjustmentModel adjustment = new ProposalAdjustmentModel();
    adjustment.setField(ProposalAdjustmentField.PRICE);
    adjustment.setNote("Private client note");
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal));
    when(adjustments.findTopByProposalIdOrderByCreatedAtDescIdDesc(42L))
        .thenReturn(Optional.of(adjustment));

    assertThat(
            service.writeProposalAdjustmentRequested(
                new ProposalEvent.AdjustmentRequested("prop-1", "carlos-uid")))
        .contains(
            new Notice(
                2L,
                NotificationType.PROPOSAL_ADJUSTMENT_REQUESTED,
                "Ajuste pedido",
                "Maria · Valor",
                Map.of(
                    "proposalToken",
                    "prop-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/propostas/prop-1")));
  }

  @Test
  void proposalWithdrawnNotifiesClientWithDriverDisplayName() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    assertThat(service.writeProposalWithdrawn(new ProposalEvent.Withdrawn("prop-1", "maria-uid")))
        .contains(
            new Notice(
                1L,
                NotificationType.PROPOSAL_WITHDRAWN,
                "Proposta retirada",
                "Carlos Souza",
                Map.of(
                    "proposalToken",
                    "prop-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/propostas/prop-1")));
  }

  @Test
  void proposalSentUsesDriverDisplayNameWithoutReadingServiceRequest() {
    ProposalModel proposal = proposal("prop-1");
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal));

    assertThat(service.writeProposalSent(new ProposalEvent.Sent("prop-1", "maria-uid")))
        .contains(
            new Notice(
                1L,
                NotificationType.PROPOSAL_RECEIVED,
                "Nova proposta",
                "Carlos Souza",
                Map.of(
                    "proposalToken",
                    "prop-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/propostas/prop-1")));
  }

  @Test
  void proposalAcceptedShowsClientFullNameBecauseContractExists() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    assertThat(
            service.writeProposalAccepted(
                new ProposalEvent.Accepted("prop-1", "carlos-uid", "contract-1")))
        .contains(
            new Notice(
                2L,
                NotificationType.PROPOSAL_ACCEPTED,
                "Proposta aceita",
                "Maria Oliveira",
                Map.of(
                    "proposalToken",
                    "prop-1",
                    "contractToken",
                    "contract-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/contratos/contract-1")));
  }

  @Test
  void proposalDeclinedShowsOnlyClientFirstName() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    assertThat(service.writeProposalDeclined(new ProposalEvent.Declined("prop-1", "carlos-uid")))
        .contains(
            new Notice(
                2L,
                NotificationType.PROPOSAL_DECLINED,
                "Proposta recusada",
                "Maria",
                Map.of(
                    "proposalToken",
                    "prop-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/propostas/prop-1")));
  }

  @Test
  void proposalKeptUsesDriverDisplayName() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    assertThat(service.writeProposalKept(new ProposalEvent.KeptCurrent("prop-1", "maria-uid")))
        .contains(
            new Notice(
                1L,
                NotificationType.PROPOSAL_KEPT,
                "Proposta mantida",
                "Carlos Souza",
                Map.of(
                    "proposalToken",
                    "prop-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/propostas/prop-1")));
  }

  @Test
  void retiredServiceRequestShowsOnlyClientFirstName() {
    ServiceRequestModel request = new ServiceRequestModel();
    request.setToken("req-1");
    request.setClientDriver(link);
    when(serviceRequests.findByToken("req-1")).thenReturn(Optional.of(request));

    assertThat(
            service.writeServiceRequestWithdrawn(
                new ServiceRequestEvent.RetiredForCompetingContract("req-1", "carlos-uid")))
        .contains(
            new Notice(
                2L,
                NotificationType.SERVICE_REQUEST_WITHDRAWN,
                "Pedido encerrado",
                "Maria fechou com outro motorista",
                Map.of(
                    "serviceRequestToken",
                    "req-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/solicitacoes/req-1")));
  }

  @Test
  void deadlineApproachingFormatsAllFourExpiringTypesInSaoPauloDate() {
    assertThat(
            service.writeDeadlineApproaching(
                new DeadlineApproachingEvent(
                    NotificationType.SERVICE_REQUEST_EXPIRING,
                    "req-1",
                    2L,
                    "Maria",
                    Instant.parse("2026-12-31T13:00:00Z"))))
        .contains(
            new Notice(
                2L,
                NotificationType.SERVICE_REQUEST_EXPIRING,
                "Pedido quase vencendo",
                "Maria · até 31/12",
                Map.of(
                    "serviceRequestToken",
                    "req-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/solicitacoes/req-1")));

    assertThat(
            service.writeDeadlineApproaching(
                new DeadlineApproachingEvent(
                    NotificationType.PROPOSAL_EXPIRING,
                    "prop-1",
                    1L,
                    "Carlos Souza",
                    Instant.parse("2027-01-04T13:00:00Z"))))
        .contains(
            new Notice(
                1L,
                NotificationType.PROPOSAL_EXPIRING,
                "Proposta quase vencendo",
                "Carlos Souza · até 04/01",
                Map.of(
                    "proposalToken",
                    "prop-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/propostas/prop-1")));

    assertThat(
            service.writeDeadlineApproaching(
                new DeadlineApproachingEvent(
                    NotificationType.PROPOSAL_ADJUSTMENT_EXPIRING,
                    "prop-1",
                    2L,
                    "Maria",
                    Instant.parse("2027-01-04T13:00:00Z"))))
        .contains(
            new Notice(
                2L,
                NotificationType.PROPOSAL_ADJUSTMENT_EXPIRING,
                "Ajuste sem resposta",
                "Maria · até 04/01",
                Map.of(
                    "proposalToken",
                    "prop-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/propostas/prop-1")));

    assertThat(
            service.writeDeadlineApproaching(
                new DeadlineApproachingEvent(
                    NotificationType.CONTRACT_SIGNATURE_EXPIRING,
                    "contract-1",
                    1L,
                    "Carlos Souza",
                    Instant.parse("2026-12-28T01:00:00Z"))))
        .contains(
            new Notice(
                1L,
                NotificationType.CONTRACT_SIGNATURE_EXPIRING,
                "Assinatura quase vencendo",
                "Carlos Souza · até 27/12",
                Map.of(
                    "contractToken",
                    "contract-1",
                    "deeplink",
                    "https://www.vanep.com.br/deeplink/contratos/contract-1")));
  }

  @Test
  void missingEntityOrUnknownRecipientReturnsEmpty() {
    when(proposals.findByToken("missing")).thenReturn(Optional.empty());
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));
    when(serviceRequests.findByToken("missing")).thenReturn(Optional.empty());

    ProposalModel missingAdjustment = proposal("prop-no-adj");
    missingAdjustment.setId(99L);
    when(proposals.findByToken("prop-no-adj")).thenReturn(Optional.of(missingAdjustment));
    when(adjustments.findTopByProposalIdOrderByCreatedAtDescIdDesc(99L))
        .thenReturn(Optional.empty());

    assertThat(
            service.writeProposalAdjustmentRequested(
                new ProposalEvent.AdjustmentRequested("prop-no-adj", "carlos-uid")))
        .isEmpty();
    assertThat(service.writeProposalSent(new ProposalEvent.Sent("missing", "maria-uid"))).isEmpty();
    assertThat(service.writeProposalSent(new ProposalEvent.Sent("prop-1", "ghost-uid"))).isEmpty();
    assertThat(
            service.writeServiceRequestWithdrawn(
                new ServiceRequestEvent.RetiredForCompetingContract("missing", "carlos-uid")))
        .isEmpty();
  }

  @Test
  void everyNotificationTypeHasTitleAndBodyInBothMessageBundlesWithoutTrailingPeriod() {
    for (NotificationType type : NotificationType.values()) {
      for (Locale locale : List.of(Locale.ROOT, PT_BR)) {
        String title = messages.getMessage(type.titleKey(), null, locale);
        assertThat(title).as("title for %s in %s", type, locale).isNotBlank().doesNotEndWith(".");
        for (String bodyKey : bodyKeysOf(type)) {
          String body = messages.getMessage(bodyKey, new Object[] {"A", "B"}, locale);
          assertThat(body)
              .as("body %s for %s in %s", bodyKey, type, locale)
              .isNotBlank()
              .doesNotEndWith(".");
        }
      }
    }
  }

  @Test
  void everyContractCancelAndRefusalReasonHasShortNotificationCopyInBothBundles() {
    for (Locale locale : List.of(Locale.ROOT, PT_BR)) {
      assertThat(
              messages.getMessage(
                  "notification.contract_document_ready.body_without_signature", null, locale))
          .isNotBlank()
          .doesNotEndWith(".");
      assertThat(
              messages.getMessage(
                  "notification.contract_cancelled.body_without_reason",
                  new Object[] {"A"},
                  locale))
          .isNotBlank()
          .doesNotEndWith(".");
      for (ContractCancelReason reason : ContractCancelReason.values()) {
        if (reason == ContractCancelReason.CLIENT_REFUSED
            || reason == ContractCancelReason.DRIVER_REFUSED) {
          continue;
        }
        assertThat(
                messages.getMessage(
                    "notification.contract_cancelled.reason." + reason, null, locale))
            .isNotBlank()
            .doesNotEndWith(".");
      }
      for (ContractRefusalReason reason : ContractRefusalReason.values()) {
        if (reason == ContractRefusalReason.OTHER) {
          continue;
        }
        assertThat(
                messages.getMessage(
                    "notification.contract_cancelled.reason." + reason, null, locale))
            .isNotBlank()
            .doesNotEndWith(".");
      }
    }
  }

  private List<String> bodyKeysOf(NotificationType type) {
    if (type == NotificationType.CONTRACT_STARTED) {
      return List.of(
          "notification.contract_started.client.body", "notification.contract_started.driver.body");
    }
    return List.of(type.bodyKey());
  }

  private ServiceRequestModel serviceRequest(String token) {
    ServiceRequestModel request = new ServiceRequestModel();
    request.setToken(token);
    request.setClientDriver(link);
    return request;
  }

  private ProposalModel proposal(String token) {
    ProposalModel proposal = new ProposalModel();
    proposal.setToken(token);
    proposal.setClientDriver(link);
    return proposal;
  }

  private UserModel user(Long id, String uid, String name) {
    UserModel user = new UserModel();
    user.setId(id);
    user.setToken(uid);
    user.setName(name);
    return user;
  }
}
