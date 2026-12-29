package br.com.vanep.notification.listener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.dto.ContractDependentNameDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.event.ContractTermEvent;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.event.ContractDocumentEvent;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.service.ContractNoticeService;
import br.com.vanep.contractsignature.service.ContractNoticeService.Notice;
import br.com.vanep.conversation.dto.ConversationMessageResponseDTO;
import br.com.vanep.conversation.enums.ConversationParticipant;
import br.com.vanep.conversation.event.ConversationMessageSentEvent;
import br.com.vanep.conversation.model.ConversationModel;
import br.com.vanep.conversation.repository.ConversationRepository;
import br.com.vanep.deadlinereminder.event.DeadlineApproachingEvent;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.event.DriverReviewEvent;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.service.NegotiationNoticeService;
import br.com.vanep.notification.service.NotificationService;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;

@ExtendWith(MockitoExtension.class)
class NotificationEventListenerTest {

  private static final Instant NOW = Instant.parse("2026-12-25T17:00:00Z");

  @Mock private NotificationService notifications;
  @Mock private ConversationRepository conversations;
  @Mock private DriverRepository drivers;
  @Mock private ProposalRepository proposals;
  @Mock private ProposalAdjustmentRepository adjustments;
  @Mock private ServiceRequestRepository serviceRequests;
  @Mock private ContractRepository contracts;
  @Mock private ContractItemRepository contractItems;
  @Mock private ContractDocumentRepository contractDocuments;
  @Mock private ContractNoticeService contractNotices;

  private ResourceBundleMessageSource messages;
  private NotificationEventListener listener;
  private UserModel maria;
  private UserModel carlos;
  private ClientModel mariaClient;
  private DriverModel carlosDriver;
  private ClientDriverModel link;

  @BeforeEach
  void setUp() {
    messages = new ResourceBundleMessageSource();
    messages.setBasename("messages");
    messages.setDefaultEncoding("UTF-8");
    messages.setFallbackToSystemLocale(false);
    listener = listenerAt(LocalTime.of(6, 0), NOW);

    maria = user(1L, "maria-uid", "Maria Oliveira");
    carlos = user(2L, "carlos-uid", "Carlos Souza Legal");
    mariaClient = new ClientModel();
    mariaClient.setUser(maria);
    carlosDriver = new DriverModel();
    carlosDriver.setUser(carlos);
    carlosDriver.setDisplayName("Carlos Souza");
    link = new ClientDriverModel();
    link.setClient(mariaClient);
    link.setDriver(carlosDriver);
  }

  private NotificationEventListener listenerAt(LocalTime startNoticeTime, Instant now) {
    Deeplinks deeplinks = new Deeplinks("https://www.vanep.com.br");
    NegotiationNoticeService negotiationNotices =
        new NegotiationNoticeService(proposals, adjustments, serviceRequests, messages, deeplinks);
    return new NotificationEventListener(
        notifications,
        negotiationNotices,
        conversations,
        drivers,
        contracts,
        contractItems,
        contractDocuments,
        contractNotices,
        new SignatureDeadlinePolicy(Duration.ofHours(48)),
        messages,
        deeplinks,
        Clock.fixed(now, ZoneOffset.UTC),
        startNoticeTime);
  }

  @Test
  void aClientMessageNotifiesTheDriverWithShortTitleAndSenderNameInBody() {
    when(conversations.findByToken("conv-1")).thenReturn(Optional.of(conversation()));

    listener.notifyMessageSent(messageSent(ConversationParticipant.CLIENT));

    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.CHAT_MESSAGE,
            "Nova mensagem",
            "Maria Oliveira",
            chatData("Maria Oliveira"));
  }

  @Test
  void aDriverMessageNotifiesTheClientWithoutExposingMessageText() {
    when(conversations.findByToken("conv-1")).thenReturn(Optional.of(conversation()));

    listener.notifyMessageSent(messageSent(ConversationParticipant.DRIVER));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CHAT_MESSAGE,
            "Nova mensagem",
            "Carlos Souza",
            chatData("Carlos Souza"));
  }

  @Test
  void aMessageOfAVanishedConversationNotifiesNoOne() {
    when(conversations.findByToken("conv-1")).thenReturn(Optional.empty());

    listener.notifyMessageSent(messageSent(ConversationParticipant.CLIENT));

    verify(notifications, never()).notifyUser(anyLong(), any(), any(), any(), any());
  }

  @Test
  void aSentServiceRequestNotifiesTheDriverWithClientFirstName() {
    ServiceRequestModel request = new ServiceRequestModel();
    request.setToken("req-1");
    request.setClientDriver(link);
    when(serviceRequests.findByToken("req-1")).thenReturn(Optional.of(request));

    listener.notifyServiceRequestSent(new ServiceRequestEvent.Sent("req-1", "carlos-uid"));

    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.SERVICE_REQUEST_RECEIVED,
            "Novo pedido",
            "Maria",
            Map.of(
                "serviceRequestToken",
                "req-1",
                "deeplink",
                "https://www.vanep.com.br/deeplink/solicitacoes/req-1"));
  }

  @Test
  void aDeclinedServiceRequestNotifiesTheClientWithoutTheNote() {
    ServiceRequestModel request = new ServiceRequestModel();
    request.setToken("req-1");
    request.setDeclineNote("Private note");
    request.setClientDriver(link);
    when(serviceRequests.findByToken("req-1")).thenReturn(Optional.of(request));

    listener.notifyServiceRequestDeclined(new ServiceRequestEvent.Declined("req-1", "maria-uid"));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.SERVICE_REQUEST_DECLINED,
            "Pedido recusado",
            "Carlos Souza",
            Map.of(
                "serviceRequestToken",
                "req-1",
                "deeplink",
                "https://www.vanep.com.br/deeplink/solicitacoes/req-1"));
  }

  @Test
  void aRequestedAdjustmentNotifiesTheDriverWithTheFieldAndNeverTheNote() {
    ProposalModel proposal = proposal("prop-1");
    proposal.setId(77L);
    ProposalAdjustmentModel adjustment = new ProposalAdjustmentModel();
    adjustment.setField(ProposalAdjustmentField.PERIOD);
    adjustment.setNote("Private note");
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal));
    when(adjustments.findTopByProposalIdOrderByCreatedAtDescIdDesc(77L))
        .thenReturn(Optional.of(adjustment));

    listener.notifyProposalAdjustmentRequested(
        new ProposalEvent.AdjustmentRequested("prop-1", "carlos-uid"));

    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.PROPOSAL_ADJUSTMENT_REQUESTED,
            "Ajuste pedido",
            "Maria · Período",
            proposalData());
  }

  @Test
  void aWithdrawnProposalNotifiesTheClientWithDriverDisplayName() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    listener.notifyProposalWithdrawn(new ProposalEvent.Withdrawn("prop-1", "maria-uid"));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.PROPOSAL_WITHDRAWN,
            "Proposta retirada",
            "Carlos Souza",
            proposalData());
  }

  @Test
  void aSentProposalNotifiesTheClientWithDriverDisplayName() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    listener.notifyProposalSent(new ProposalEvent.Sent("prop-1", "maria-uid"));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.PROPOSAL_RECEIVED,
            "Nova proposta",
            "Carlos Souza",
            proposalData());
  }

  @Test
  void anAcceptedProposalNotifiesTheDriverWithClientFullName() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    listener.notifyProposalAccepted(
        new ProposalEvent.Accepted("prop-1", "carlos-uid", "contract-1"));

    verify(notifications)
        .notifyUser(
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
                "https://www.vanep.com.br/deeplink/contratos/contract-1"));
  }

  @Test
  void aDeclinedProposalNotifiesTheDriverWithClientFirstName() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    listener.notifyProposalDeclined(new ProposalEvent.Declined("prop-1", "carlos-uid"));

    verify(notifications)
        .notifyUser(
            2L, NotificationType.PROPOSAL_DECLINED, "Proposta recusada", "Maria", proposalData());
  }

  @Test
  void aKeptProposalNotifiesTheClientWithDriverDisplayName() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    listener.notifyProposalKept(new ProposalEvent.KeptCurrent("prop-1", "maria-uid"));

    verify(notifications)
        .notifyUser(
            1L, NotificationType.PROPOSAL_KEPT, "Proposta mantida", "Carlos Souza", proposalData());
  }

  @Test
  void anApprovedDriverIsNotified() {
    when(drivers.findByToken("driver-1")).thenReturn(Optional.of(carlosDriver));

    listener.notifyDriverReviewed(new DriverReviewEvent.Approved("driver-1"));

    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.DRIVER_APPROVED,
            "Cadastro aprovado",
            "Você já pode receber pedidos",
            Map.of("deeplink", "https://www.vanep.com.br/deeplink/motorista/cadastro"));
  }

  @Test
  void aRejectedDriverIsNotified() {
    when(drivers.findByToken("driver-1")).thenReturn(Optional.of(carlosDriver));

    listener.notifyDriverReviewed(new DriverReviewEvent.Rejected("driver-1"));

    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.DRIVER_REJECTED,
            "Cadastro recusado",
            "Veja o motivo",
            Map.of("deeplink", "https://www.vanep.com.br/deeplink/motorista/cadastro"));
  }

  @Test
  void aProposalForAnUnknownUserNotifiesNoOneAndDoesNotThrow() {
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal("prop-1")));

    listener.notifyProposalSent(new ProposalEvent.Sent("prop-1", "ghost-uid"));

    verify(notifications, never()).notifyUser(anyLong(), any(), any(), any(), any());
  }

  @Test
  void aReviewOfAVanishedDriverNotifiesNoOne() {
    when(drivers.findByToken("driver-1")).thenReturn(Optional.empty());

    listener.notifyDriverReviewed(new DriverReviewEvent.Approved("driver-1"));

    verify(notifications, never()).notifyUser(anyLong(), any(), any(), any(), any());
  }

  @Test
  void aLateDocumentWithSendingRequestedNotifiesClientWithEarliestDeadline() {
    stubContractWithDocument("contract-1", true);

    listener.notifyContractDocumentReady(
        new ContractDocumentEvent.Ready("contract-1", true, false));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CONTRACT_DOCUMENT_READY,
            "Seu contrato está pronto",
            "Revise e assine até 27/12",
            contractData());
    verify(notifications, never()).notifyUser(eq(2L), any(), any(), any(), any());
  }

  @Test
  void aLateDocumentNearMidnightFormatsTheDeadlineInSaoPauloZone() {
    stubContractWithDocument("contract-1", true);

    listenerAt(LocalTime.of(6, 0), Instant.parse("2026-12-26T01:00:00Z"))
        .notifyContractDocumentReady(new ContractDocumentEvent.Ready("contract-1", false, true));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CONTRACT_DOCUMENT_READY,
            "Seu contrato está pronto",
            "Revise e assine até 27/12",
            contractData());
  }

  @Test
  void aLateDocumentWithoutSendingRequestedOmitsTheDeadline() {
    stubContractWithDocument("contract-1", false);

    listener.notifyContractDocumentReady(
        new ContractDocumentEvent.Ready("contract-1", false, true));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CONTRACT_DOCUMENT_READY,
            "Seu contrato está pronto",
            "Revise o contrato",
            contractData());
    verify(notifications, never()).notifyUser(eq(2L), any(), any(), any(), any());
  }

  @Test
  void aFastDocumentReadyNotifiesNobody() {
    listener.notifyContractDocumentReady(
        new ContractDocumentEvent.Ready("contract-1", false, false));

    verify(notifications, never()).notifyUser(anyLong(), any(), any(), any(), any());
    verify(contracts, never()).findByToken(any());
  }

  @Test
  void aReadyDocumentOfACancelledContractNotifiesNobody() {
    ContractModel cancelled = new ContractModel();
    cancelled.setId(99L);
    cancelled.setToken("contract-1");
    cancelled.setStatus(ContractStatus.CANCELLED);
    when(contracts.findByToken("contract-1")).thenReturn(Optional.of(cancelled));

    listener.notifyContractDocumentReady(
        new ContractDocumentEvent.Ready("contract-1", true, false));

    verify(notifications, never()).notifyUser(anyLong(), any(), any(), any(), any());
    verify(contractDocuments, never()).findByContractId(anyLong());
  }

  @Test
  void everyNoticeOfAContractSignatureIsSentWithTheContractToken() {
    ContractSignatureEvent event = new ContractSignatureEvent.Signed("contract-1");
    when(contractNotices.write(event))
        .thenReturn(
            List.of(
                new Notice(maria, NotificationType.CONTRACT_SIGNED, "Title", "For Maria"),
                new Notice(carlos, NotificationType.CONTRACT_SIGNED, "Title", "For Carlos")));

    listener.notifyContractSignature(event);

    Map<String, String> data = contractData();
    verify(notifications)
        .notifyUser(1L, NotificationType.CONTRACT_SIGNED, "Title", "For Maria", data);
    verify(notifications)
        .notifyUser(2L, NotificationType.CONTRACT_SIGNED, "Title", "For Carlos", data);
  }

  @Test
  void aRetiredServiceRequestNotifiesOnlyTheDriverWithClientFirstNameAndDeeplink() {
    ServiceRequestModel request = new ServiceRequestModel();
    request.setToken("req-1");
    request.setClientDriver(link);
    when(serviceRequests.findByToken("req-1")).thenReturn(Optional.of(request));

    listener.notifyServiceRequestWithdrawn(
        new ServiceRequestEvent.RetiredForCompetingContract("req-1", "carlos-uid"));

    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.SERVICE_REQUEST_WITHDRAWN,
            "Pedido encerrado",
            "Maria fechou com outro motorista",
            Map.of(
                "serviceRequestToken",
                "req-1",
                "deeplink",
                "https://www.vanep.com.br/deeplink/solicitacoes/req-1"));
    verify(notifications, never()).notifyUser(eq(1L), any(), any(), any(), any());
  }

  @Test
  void aDeadlineApproachingEventNotifiesTheRecipientWithFormattedDate() {
    listener.notifyDeadlineApproaching(
        new DeadlineApproachingEvent(
            NotificationType.CONTRACT_SIGNATURE_EXPIRING,
            "contract-1",
            1L,
            "Carlos Souza",
            Instant.parse("2026-12-28T01:00:00Z")));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CONTRACT_SIGNATURE_EXPIRING,
            "Assinatura quase vencendo",
            "Carlos Souza · até 27/12",
            contractData());
  }

  @Test
  void aVanishedRetiredServiceRequestNotifiesNoOne() {
    when(serviceRequests.findByToken("req-1")).thenReturn(Optional.empty());

    listener.notifyServiceRequestWithdrawn(
        new ServiceRequestEvent.RetiredForCompetingContract("req-1", "carlos-uid"));

    verifyNoInteractions(notifications);
  }

  @Test
  void aStartedContractFormatsOneStudentAndUsesConfiguredNoticeTime() {
    ContractModel single = startedContract(98L, "contract-1");
    when(contracts.findByToken("contract-1")).thenReturn(Optional.of(single));
    when(contractItems.findDependentNamesByContractIdIn(List.of(98L)))
        .thenReturn(
            List.of(
                new ContractDependentNameDTO(98L, (String) null),
                new ContractDependentNameDTO(98L, "   "),
                new ContractDependentNameDTO(98L, "Lucas Costa")));

    listenerAt(LocalTime.of(7, 30), NOW)
        .notifyContractStarted(new ContractTermEvent.Started("contract-1"));

    Instant expectedSevenThirty = Instant.parse("2027-02-01T10:30:00Z");
    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CONTRACT_STARTED,
            "Início do transporte",
            "Lucas com Carlos Souza",
            contractData(),
            expectedSevenThirty);
    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.CONTRACT_STARTED,
            "Início do transporte",
            "Lucas · Maria Oliveira",
            contractData(),
            expectedSevenThirty);
  }

  @Test
  void aStartedContractNotifiesBothPartiesWithFirstNamesAndSixAmSaoPauloPush() {
    ContractModel contract = startedContract(99L, "contract-1");
    when(contracts.findByToken("contract-1")).thenReturn(Optional.of(contract));
    when(contractItems.findDependentNamesByContractIdIn(List.of(99L)))
        .thenReturn(
            List.of(
                new ContractDependentNameDTO(99L, "Lucas Costa"),
                new ContractDependentNameDTO(99L, "Ana Clara Costa"),
                new ContractDependentNameDTO(99L, "Pedro Henrique Costa")));

    listener.notifyContractStarted(new ContractTermEvent.Started("contract-1"));

    Instant expectedPushAt = Instant.parse("2027-02-01T09:00:00Z");
    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CONTRACT_STARTED,
            "Início do transporte",
            "Lucas, Ana e Pedro com Carlos Souza",
            contractData(),
            expectedPushAt);
    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.CONTRACT_STARTED,
            "Início do transporte",
            "Lucas, Ana e Pedro · Maria Oliveira",
            contractData(),
            expectedPushAt);
  }

  @Test
  void aStartedContractThatVanishedHasNoValidNamesOrFailsFormattingNotifiesNoOne() {
    when(contracts.findByToken("missing")).thenReturn(Optional.empty());
    listener.notifyContractStarted(new ContractTermEvent.Started("missing"));

    ContractModel emptyContract = startedContract(100L, "empty");
    when(contracts.findByToken("empty")).thenReturn(Optional.of(emptyContract));
    when(contractItems.findDependentNamesByContractIdIn(List.of(100L)))
        .thenReturn(
            List.of(
                new ContractDependentNameDTO(100L, (String) null),
                new ContractDependentNameDTO(100L, "   ")));
    listener.notifyContractStarted(new ContractTermEvent.Started("empty"));

    ContractModel broken = startedContract(101L, "broken");
    broken.setStartsOn(null);
    when(contracts.findByToken("broken")).thenReturn(Optional.of(broken));
    when(contractItems.findDependentNamesByContractIdIn(List.of(101L)))
        .thenReturn(List.of(new ContractDependentNameDTO(101L, "Lucas Costa")));
    listener.notifyContractStarted(new ContractTermEvent.Started("broken"));

    ServiceRequestModel brokenRequest = new ServiceRequestModel();
    brokenRequest.setToken("broken-req");
    when(serviceRequests.findByToken("broken-req")).thenReturn(Optional.of(brokenRequest));
    listener.notifyServiceRequestWithdrawn(
        new ServiceRequestEvent.RetiredForCompetingContract("broken-req", "carlos-uid"));

    verifyNoInteractions(notifications);
  }

  private ProposalModel proposal(String token) {
    ProposalModel proposal = new ProposalModel();
    proposal.setToken(token);
    proposal.setClientDriver(link);
    return proposal;
  }

  private ContractModel startedContract(Long id, String token) {
    ContractModel contract = new ContractModel();
    contract.setId(id);
    contract.setToken(token);
    contract.setStartsOn(LocalDate.of(2027, 2, 1));
    contract.setClientDriver(link);
    return contract;
  }

  private static Map<String, String> chatData(String counterpartName) {
    return Map.of(
        "conversationToken",
        "conv-1",
        "counterpartName",
        counterpartName,
        "deeplink",
        "https://www.vanep.com.br/deeplink/conversas/conv-1");
  }

  private static Map<String, String> proposalData() {
    return Map.of(
        "proposalToken",
        "prop-1",
        "deeplink",
        "https://www.vanep.com.br/deeplink/propostas/prop-1");
  }

  private static Map<String, String> contractData() {
    return Map.of(
        "contractToken",
        "contract-1",
        "deeplink",
        "https://www.vanep.com.br/deeplink/contratos/contract-1");
  }

  private void stubContractWithDocument(String contractToken, boolean sendingRequested) {
    ContractModel contract = new ContractModel();
    contract.setId(99L);
    contract.setToken(contractToken);
    contract.setStatus(ContractStatus.AWAITING_SIGNATURES);
    contract.setClientDriver(link);
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(99L);
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    if (sendingRequested) {
      document.setSignatureSendJobToken("send-job-1");
    }
    when(contracts.findByToken(contractToken)).thenReturn(Optional.of(contract));
    when(contractDocuments.findByContractId(99L)).thenReturn(Optional.of(document));
  }

  private ConversationModel conversation() {
    ConversationModel conversation = new ConversationModel();
    conversation.setToken("conv-1");
    conversation.setClient(mariaClient);
    conversation.setDriver(carlosDriver);
    return conversation;
  }

  private ConversationMessageSentEvent messageSent(ConversationParticipant sender) {
    return new ConversationMessageSentEvent(
        "conv-1",
        new ConversationMessageResponseDTO("msg-1", "Oi", sender, Instant.now()),
        "maria-uid",
        "carlos-uid");
  }

  private UserModel user(Long id, String uid, String name) {
    UserModel user = new UserModel();
    user.setId(id);
    user.setToken(uid);
    user.setName(name);
    return user;
  }
}
