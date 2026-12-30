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
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.service.ContractNoticeService;
import br.com.vanep.contractsignature.service.ContractNoticeService.Notice;
import br.com.vanep.conversation.dto.ConversationMessageResponseDTO;
import br.com.vanep.conversation.enums.ConversationParticipant;
import br.com.vanep.conversation.event.ConversationMessageSentEvent;
import br.com.vanep.conversation.model.ConversationModel;
import br.com.vanep.conversation.repository.ConversationRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.event.DriverReviewEvent;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.service.NotificationService;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.shared.deeplink.Deeplinks;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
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

  @Mock private NotificationService notifications;
  @Mock private UserRepository users;
  @Mock private ConversationRepository conversations;
  @Mock private DriverRepository drivers;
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

  @BeforeEach
  void setUp() {
    messages = new ResourceBundleMessageSource();
    messages.setBasename("messages");
    messages.setDefaultEncoding("UTF-8");
    messages.setFallbackToSystemLocale(false);
    listener = listenerAt(LocalTime.of(6, 0));

    maria = user(1L, "maria-uid", "Maria");
    carlos = user(2L, "carlos-uid", "Carlos");
    mariaClient = new ClientModel();
    mariaClient.setUser(maria);
    carlosDriver = new DriverModel();
    carlosDriver.setUser(carlos);
    carlosDriver.setDisplayName("Trans Vans");
  }

  private NotificationEventListener listenerAt(LocalTime startNoticeTime) {
    return new NotificationEventListener(
        notifications,
        users,
        conversations,
        drivers,
        serviceRequests,
        contracts,
        contractItems,
        contractDocuments,
        contractNotices,
        messages,
        new Deeplinks("https://www.vanep.com.br"),
        startNoticeTime);
  }

  @Test
  void aClientMessageNotifiesTheDriverWithTheSendersName() {
    when(conversations.findByToken("conv-1")).thenReturn(Optional.of(conversation()));

    listener.notifyMessageSent(messageSent(ConversationParticipant.CLIENT));

    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.CHAT_MESSAGE,
            "Nova mensagem de Maria",
            "Toque para abrir a conversa.",
            chatData("Maria"));
  }

  @Test
  void aDriverMessageNotifiesTheClient() {
    when(conversations.findByToken("conv-1")).thenReturn(Optional.of(conversation()));

    listener.notifyMessageSent(messageSent(ConversationParticipant.DRIVER));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CHAT_MESSAGE,
            "Nova mensagem de Trans Vans",
            "Toque para abrir a conversa.",
            chatData("Trans Vans"));
  }

  @Test
  void aMessageOfAVanishedConversationNotifiesNoOne() {
    when(conversations.findByToken("conv-1")).thenReturn(Optional.empty());

    listener.notifyMessageSent(messageSent(ConversationParticipant.CLIENT));

    verify(notifications, never()).notifyUser(anyLong(), any(), any(), any(), any());
  }

  @Test
  void aSentProposalNotifiesTheClient() {
    when(users.findByToken("maria-uid")).thenReturn(Optional.of(maria));

    listener.notifyProposalSent(new ProposalEvent.Sent("prop-1", "maria-uid"));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.PROPOSAL_RECEIVED,
            "Nova proposta",
            "Você recebeu uma proposta de transporte. Toque para ver os detalhes.",
            proposalData());
  }

  @Test
  void anAcceptedProposalNotifiesTheDriver() {
    when(users.findByToken("carlos-uid")).thenReturn(Optional.of(carlos));

    listener.notifyProposalAccepted(
        new ProposalEvent.Accepted("prop-1", "carlos-uid", "contract-1"));

    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.PROPOSAL_ACCEPTED,
            "Proposta aceita, contrato gerado",
            "O responsável aceitou a sua proposta e o contrato foi gerado. Ele aguarda as assinaturas.",
            Map.of(
                "proposalToken",
                "prop-1",
                "contractToken",
                "contract-1",
                "deeplink",
                "https://www.vanep.com.br/deeplink/contratos/contract-1"));
  }

  @Test
  void aDeclinedProposalNotifiesTheDriver() {
    when(users.findByToken("carlos-uid")).thenReturn(Optional.of(carlos));

    listener.notifyProposalDeclined(new ProposalEvent.Declined("prop-1", "carlos-uid"));

    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.PROPOSAL_DECLINED,
            "Proposta recusada",
            "O responsável recusou a sua proposta.",
            proposalData());
  }

  @Test
  void aKeptProposalNotifiesTheClient() {
    when(users.findByToken("maria-uid")).thenReturn(Optional.of(maria));

    listener.notifyProposalKept(new ProposalEvent.KeptCurrent("prop-1", "maria-uid"));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.PROPOSAL_KEPT,
            "Proposta mantida",
            "O motorista manteve a proposta como está. Toque para ver os detalhes.",
            proposalData());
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
            "Seu cadastro de motorista foi aprovado. Você já pode receber pedidos.",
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
            "Seu cadastro de motorista foi recusado. Toque para ver o motivo.",
            Map.of("deeplink", "https://www.vanep.com.br/deeplink/motorista/cadastro"));
  }

  @Test
  void aProposalForAnUnknownUserNotifiesNoOneAndDoesNotThrow() {
    when(users.findByToken("ghost-uid")).thenReturn(Optional.empty());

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
  void aDocumentReadyAfterFailureNotifiesOnlyTheClientWithDriverNameFromSnapshot() {
    stubContractWithDocument("contract-1");

    listener.notifyContractDocumentReady(
        new ContractDocumentEvent.Ready("contract-1", true, false));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CONTRACT_DOCUMENT_READY,
            "Seu contrato está pronto",
            "Revise e assine o contrato com Carlos Ribeiro.",
            contractData());
    verify(notifications, never()).notifyUser(eq(2L), any(), any(), any(), any());
  }

  @Test
  void aDocumentReadyAfterSixtySecondsNotifiesOnlyTheClient() {
    stubContractWithDocument("contract-1");

    listener.notifyContractDocumentReady(
        new ContractDocumentEvent.Ready("contract-1", false, true));

    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CONTRACT_DOCUMENT_READY,
            "Seu contrato está pronto",
            "Revise e assine o contrato com Carlos Ribeiro.",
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
  void aRetiredServiceRequestNotifiesOnlyTheDriverWithClientNameAndDeeplink() {
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(mariaClient);
    link.setDriver(carlosDriver);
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
            "Solicitação encerrada",
            "A família de Maria contratou outro motorista.",
            Map.of(
                "serviceRequestToken",
                "req-1",
                "deeplink",
                "https://www.vanep.com.br/deeplink/solicitacoes/req-1"));
    verify(notifications, never()).notifyUser(eq(1L), any(), any(), any(), any());
  }

  @Test
  void aVanishedRetiredServiceRequestNotifiesNoOne() {
    when(serviceRequests.findByToken("req-1")).thenReturn(Optional.empty());

    listener.notifyServiceRequestWithdrawn(
        new ServiceRequestEvent.RetiredForCompetingContract("req-1", "carlos-uid"));

    verifyNoInteractions(notifications);
  }

  @Test
  void aStartedContractFormatsOneTwoAndThreeDependentsAndUsesConfiguredNoticeTime() {
    ContractModel single = startedContract(98L, "contract-1");
    when(contracts.findByToken("contract-1")).thenReturn(Optional.of(single));
    when(contractItems.findDependentNamesByContractIdIn(List.of(98L)))
        .thenReturn(
            List.of(
                new ContractDependentNameDTO(98L, (String) null),
                new ContractDependentNameDTO(98L, "   "),
                new ContractDependentNameDTO(98L, "Lucas Costa")));

    listenerAt(LocalTime.of(7, 30))
        .notifyContractStarted(new ContractTermEvent.Started("contract-1"));

    Instant expectedSevenThirty = Instant.parse("2027-02-01T10:30:00Z");
    verify(notifications)
        .notifyUser(
            1L,
            NotificationType.CONTRACT_STARTED,
            "Início do transporte",
            "O transporte de Lucas com Trans Vans tem início hoje.",
            contractData(),
            expectedSevenThirty);
    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.CONTRACT_STARTED,
            "Início do transporte",
            "O transporte de Lucas (Maria) tem início hoje.",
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
            "O transporte de Lucas, Ana e Pedro com Trans Vans tem início hoje.",
            contractData(),
            expectedPushAt);
    verify(notifications)
        .notifyUser(
            2L,
            NotificationType.CONTRACT_STARTED,
            "Início do transporte",
            "O transporte de Lucas, Ana e Pedro (Maria) tem início hoje.",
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

  private ContractModel startedContract(Long id, String token) {
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(mariaClient);
    link.setDriver(carlosDriver);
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

  private void stubContractWithDocument(String contractToken) {
    stubContractWithDocument(contractToken, ContractStatus.AWAITING_SIGNATURES);
  }

  private void stubContractWithDocument(String contractToken, ContractStatus status) {
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(mariaClient);
    link.setDriver(carlosDriver);
    ContractModel contract = new ContractModel();
    contract.setId(99L);
    contract.setToken(contractToken);
    contract.setStatus(status);
    contract.setClientDriver(link);
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(99L);
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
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
