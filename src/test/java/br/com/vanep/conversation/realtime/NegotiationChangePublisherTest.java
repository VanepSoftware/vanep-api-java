package br.com.vanep.conversation.realtime;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.event.ContractTermEvent;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.event.ContractDocumentEvent;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import br.com.vanep.user.model.UserModel;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

@ExtendWith(MockitoExtension.class)
class NegotiationChangePublisherTest {

  private static final String QUEUE = "/queue/negotiation-changes";

  @Mock private SimpMessagingTemplate messaging;
  @Mock private ContractRepository contracts;

  @InjectMocks private NegotiationChangePublisher publisher;

  static Stream<Arguments> requestEvents() {
    return Stream.of(
        Arguments.of(new ServiceRequestEvent.Sent("r", "driver-uid"), "driver-uid"),
        Arguments.of(new ServiceRequestEvent.Declined("r", "client-uid"), "client-uid"),
        Arguments.of(new ServiceRequestEvent.Withdrawn("r", "driver-uid"), "driver-uid"),
        Arguments.of(
            new ServiceRequestEvent.RetiredForCompetingContract("r", "driver-uid"), "driver-uid"));
  }

  static Stream<Arguments> proposalEvents() {
    return Stream.of(
        Arguments.of(new ProposalEvent.Sent("p", "client-uid"), "client-uid"),
        Arguments.of(new ProposalEvent.Withdrawn("p", "client-uid"), "client-uid"),
        Arguments.of(new ProposalEvent.KeptCurrent("p", "client-uid"), "client-uid"),
        Arguments.of(
            new ProposalEvent.AdjustmentRequested("p", "driver-uid", ProposalAdjustmentField.PRICE),
            "driver-uid"),
        Arguments.of(new ProposalEvent.Accepted("p", "driver-uid", "c"), "driver-uid"),
        Arguments.of(new ProposalEvent.Declined("p", "driver-uid"), "driver-uid"));
  }

  @ParameterizedTest
  @MethodSource("requestEvents")
  void aRequestChangeReachesOnlyTheOtherSide(ServiceRequestEvent event, String uid) {
    publisher.publishRequestChange(event);

    verify(messaging).convertAndSendToUser(uid, QUEUE, Map.of());
    verifyNoMoreInteractions(messaging);
  }

  @ParameterizedTest
  @MethodSource("proposalEvents")
  void aProposalChangeReachesOnlyTheOtherSide(ProposalEvent event, String uid) {
    publisher.publishProposalChange(event);

    verify(messaging).convertAndSendToUser(uid, QUEUE, Map.of());
    verifyNoMoreInteractions(messaging);
  }

  @Test
  void aContractChangeReachesBothParties() {
    when(contracts.findByToken("c")).thenReturn(Optional.of(contract()));

    publisher.publishSignatureChange(new ContractSignatureEvent.Signed("c"));

    verifyBothParties();
  }

  @Test
  void aReadyDocumentReachesBothParties() {
    when(contracts.findByToken("c")).thenReturn(Optional.of(contract()));

    publisher.publishDocumentReady(new ContractDocumentEvent.Ready("c", false, false));

    verifyBothParties();
  }

  @Test
  void aStartedContractReachesBothParties() {
    when(contracts.findByToken("c")).thenReturn(Optional.of(contract()));

    publisher.publishContractStarted(new ContractTermEvent.Started("c"));

    verifyBothParties();
  }

  @Test
  void aContractThatNoLongerExistsTellsNobody() {
    when(contracts.findByToken("c")).thenReturn(Optional.empty());

    publisher.publishSignatureChange(new ContractSignatureEvent.ClientSigned("c"));

    verifyNoInteractions(messaging);
  }

  private void verifyBothParties() {
    verify(messaging).convertAndSendToUser("client-uid", QUEUE, Map.of());
    verify(messaging).convertAndSendToUser("driver-uid", QUEUE, Map.of());
  }

  private ContractModel contract() {
    ClientModel client = new ClientModel();
    client.setUser(user("client-uid"));
    DriverModel driver = new DriverModel();
    driver.setUser(user("driver-uid"));
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    ContractModel contract = new ContractModel();
    contract.setClientDriver(link);
    return contract;
  }

  private UserModel user(String uid) {
    UserModel user = new UserModel();
    user.setToken(uid);
    return user;
  }
}
