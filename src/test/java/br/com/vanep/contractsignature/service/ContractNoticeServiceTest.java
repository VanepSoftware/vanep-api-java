package br.com.vanep.contractsignature.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.service.ContractNoticeService.Notice;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.user.model.UserModel;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;

@ExtendWith(MockitoExtension.class)
class ContractNoticeServiceTest {

  private static final String TOKEN = "contract-1";

  @Mock private ContractRepository contracts;
  @Mock private ContractDocumentRepository documents;

  private final UserModel maria = new UserModel();
  private final UserModel carlos = new UserModel();
  private final ContractModel contract = new ContractModel();
  private final ContractDocumentModel document = new ContractDocumentModel();
  private ContractNoticeService notices;

  @BeforeEach
  void setUp() {
    ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
    messages.setBasename("messages");
    messages.setDefaultEncoding("UTF-8");
    messages.setFallbackToSystemLocale(false);
    notices =
        new ContractNoticeService(
            contracts, documents, new SignatureDeadlinePolicy(Duration.ofHours(48)), messages);

    ClientModel client = new ClientModel();
    client.setUser(maria);
    DriverModel driver = new DriverModel();
    driver.setUser(carlos);
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    contract.setId(99L);
    contract.setStatus(ContractStatus.AWAITING_SIGNATURES);
    contract.setClientDriver(link);
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
  }

  @Test
  void theDriverIsToldTheirTurnWithTheDeadlineInSaoPauloTime() {
    stubContract();
    document.setSignatureClientSignedAt(Instant.parse("2026-12-03T17:30:00Z"));

    assertThat(notices.write(new ContractSignatureEvent.ClientSigned(TOKEN)))
        .containsExactly(
            new Notice(
                carlos,
                NotificationType.CONTRACT_AWAITING_DRIVER_SIGNATURE,
                "Contrato aguardando sua assinatura",
                "Maria Conceição assinou o contrato de transporte de João. Revise e assine até"
                    + " 05/12 às 14:30 para confirmar a vaga."));
  }

  @Test
  void theFirstNamesOfSeveralStudentsAreJoined() {
    stubContract();
    document.setTermsSnapshot(TermsSnapshotFixtures.twoDependentsWithFee());
    document.setSignatureClientSignedAt(Instant.parse("2026-12-03T17:30:00Z"));

    assertThat(notices.write(new ContractSignatureEvent.ClientSigned(TOKEN)))
        .singleElement()
        .satisfies(
            notice ->
                assertThat(notice.body()).contains("o contrato de transporte de João e Ana."));
  }

  @Test
  void aContractCancelledInTheMeantimeIsNobodysTurn() {
    stubContract();
    contract.setStatus(ContractStatus.CANCELLED);

    assertThat(notices.write(new ContractSignatureEvent.ClientSigned(TOKEN))).isEmpty();
  }

  @Test
  void eachPartyReadsThatTheContractWithTheOtherWasSigned() {
    stubContract();

    assertThat(notices.write(new ContractSignatureEvent.Signed(TOKEN)))
        .containsExactly(
            new Notice(
                maria,
                NotificationType.CONTRACT_SIGNED,
                "Contrato assinado",
                "O contrato com Carlos Ribeiro foi assinado pelas duas partes. O transporte começa"
                    + " em 01/02/2027."),
            new Notice(
                carlos,
                NotificationType.CONTRACT_SIGNED,
                "Contrato assinado",
                "O contrato com Maria Conceição foi assinado pelas duas partes. O transporte começa"
                    + " em 01/02/2027."));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          CLIENT_REFUSED    | FOUND_ANOTHER_TRANSPORT | recusado por Maria Conceição: encontrou outro transporte
          CLIENT_REFUSED    | NO_LONGER_NEEDED        | recusado por Maria Conceição: não precisa mais do transporte
          CLIENT_REFUSED    | DISAGREE_WITH_TERMS     | recusado por Maria Conceição: não concorda com os termos
          CLIENT_REFUSED    | OTHER                   | recusado por Maria Conceição: outro motivo
          DRIVER_REFUSED    | NO_SEATS                | recusado por Carlos Ribeiro: não há mais vaga na van
          DRIVER_REFUSED    | CANNOT_SERVE_ROUTE      | recusado por Carlos Ribeiro: não consegue atender o trajeto
          DRIVER_REFUSED    | WRONG_CONTRACT_DATA     | recusado por Carlos Ribeiro: os dados do contrato estão errados
          SIGNATURE_EXPIRED |                         | o prazo para assinar terminou
          SLOT_TAKEN        |                         | a vaga já foi preenchida por outro contrato
          ADMIN_CANCELLED   |                         | cancelado pela equipe Vanep
          """)
  void eachPartyReadsWhyTheContractWasCancelled(
      ContractCancelReason reason, ContractRefusalReason refusalReason, String text) {
    stubContract();
    document.setRefusalNote("A private note");

    assertThat(notices.write(new ContractSignatureEvent.Cancelled(TOKEN, reason, refusalReason)))
        .containsExactly(
            new Notice(
                maria,
                NotificationType.CONTRACT_CANCELLED,
                "Contrato cancelado",
                "O contrato com Carlos Ribeiro foi cancelado: " + text + "."),
            new Notice(
                carlos,
                NotificationType.CONTRACT_CANCELLED,
                "Contrato cancelado",
                "O contrato com Maria Conceição foi cancelado: " + text + "."));
  }

  @Test
  void aVanishedContractHasNothingToTell() {
    when(contracts.findByToken(TOKEN)).thenReturn(Optional.empty());

    assertThat(notices.write(new ContractSignatureEvent.Signed(TOKEN))).isEmpty();
  }

  private void stubContract() {
    when(contracts.findByToken(TOKEN)).thenReturn(Optional.of(contract));
    when(documents.findByContractId(99L)).thenReturn(Optional.of(document));
  }
}
