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
    driver.setDisplayName(driver.getUser().getName());
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    contract.setId(99L);
    contract.setStatus(ContractStatus.AWAITING_SIGNATURES);
    contract.setClientDriver(link);
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
  }

  @Test
  void theDriverIsToldTheirTurnWithShortTitleAndSaoPauloDate() {
    stubContract();
    document.setSignatureClientSignedAt(Instant.parse("2026-12-25T17:00:00Z"));

    assertThat(notices.write(new ContractSignatureEvent.ClientSigned(TOKEN)))
        .containsExactly(
            new Notice(
                carlos,
                NotificationType.CONTRACT_AWAITING_DRIVER_SIGNATURE,
                "Contrato para assinar",
                "Maria Conceição · até 27/12"));
  }

  @Test
  void aDriverDeadlineNearMidnightUsesTheSaoPauloCalendarDate() {
    stubContract();
    document.setSignatureClientSignedAt(Instant.parse("2026-12-26T01:00:00Z"));

    assertThat(notices.write(new ContractSignatureEvent.ClientSigned(TOKEN)))
        .containsExactly(
            new Notice(
                carlos,
                NotificationType.CONTRACT_AWAITING_DRIVER_SIGNATURE,
                "Contrato para assinar",
                "Maria Conceição · até 27/12"));
  }

  @Test
  void aContractCancelledInTheMeantimeIsNobodysTurn() {
    stubContract();
    contract.setStatus(ContractStatus.CANCELLED);

    assertThat(notices.write(new ContractSignatureEvent.ClientSigned(TOKEN))).isEmpty();
  }

  @Test
  void signedContractHasShortPushCopyAndKeepsFullEmailMessage() {
    stubContract();

    assertThat(notices.write(new ContractSignatureEvent.Signed(TOKEN)))
        .containsExactly(
            new Notice(
                maria,
                NotificationType.CONTRACT_SIGNED,
                "Contrato assinado",
                "Pelas duas partes",
                "O contrato com Carlos Ribeiro foi assinado pelas duas partes. O transporte começa"
                    + " em 01/02/2027."),
            new Notice(
                carlos,
                NotificationType.CONTRACT_SIGNED,
                "Contrato assinado",
                "Pelas duas partes",
                "O contrato com Maria Conceição foi assinado pelas duas partes. O transporte começa"
                    + " em 01/02/2027."));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          SIGNATURE_EXPIRED | prazo vencido       | o prazo para assinar terminou
          SLOT_TAKEN        | vaga já preenchida  | a vaga já foi preenchida por outro contrato
          ADMIN_CANCELLED   | pela equipe Vanep   | decisão da equipe Vanep
          """)
  void bothPartiesReadShortPushAndFullEmailWhyTheContractWasCancelled(
      ContractCancelReason reason, String shortReason, String emailReason) {
    stubContract();

    assertThat(notices.write(new ContractSignatureEvent.Cancelled(TOKEN, reason, null)))
        .containsExactly(
            cancelled(
                maria,
                "Carlos Ribeiro · " + shortReason,
                "O contrato com Carlos Ribeiro foi cancelado. Motivo: " + emailReason + "."),
            cancelled(
                carlos,
                "Maria Conceição · " + shortReason,
                "O contrato com Maria Conceição foi cancelado. Motivo: " + emailReason + "."));
  }

  // Whoever refused did it in the app; only the other party is told, with the short push reason
  // and the full e-mail reason.
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          CLIENT_REFUSED | FOUND_ANOTHER_TRANSPORT | DRIVER | Maria Conceição | encontrou outro transporte  | encontrou outro transporte
          CLIENT_REFUSED | NO_LONGER_NEEDED        | DRIVER | Maria Conceição | não precisa mais            | não precisa mais do transporte
          CLIENT_REFUSED | DISAGREE_WITH_TERMS     | DRIVER | Maria Conceição | não concordou com os termos | não concorda com os termos
          DRIVER_REFUSED | NO_SEATS                | CLIENT | Carlos Ribeiro  | sem vaga na van             | não há mais vaga na van
          DRIVER_REFUSED | CANNOT_SERVE_ROUTE      | CLIENT | Carlos Ribeiro  | não atende o trajeto        | não consegue atender o trajeto
          DRIVER_REFUSED | WRONG_CONTRACT_DATA     | CLIENT | Carlos Ribeiro  | dados errados               | os dados do contrato estão errados
          """)
  void onlyTheOtherPartyReadsARefusal(
      ContractCancelReason reason,
      ContractRefusalReason refusalReason,
      String recipient,
      String refusedBy,
      String shortReason,
      String emailReason) {
    stubContract();
    UserModel other = recipient.equals("CLIENT") ? maria : carlos;

    assertThat(notices.write(new ContractSignatureEvent.Cancelled(TOKEN, reason, refusalReason)))
        .containsExactly(
            cancelled(
                other,
                refusedBy + " · " + shortReason,
                "O contrato com " + refusedBy + " foi cancelado. Motivo: " + emailReason + "."));
  }

  // The note of "Outro" is never shared, and "outro motivo" tells nothing.
  @Test
  void aRefusalForAnotherReasonShowsOnlyTheNameInPushAndOmitsReasonInEmail() {
    stubContract();
    document.setRefusalNote("A private note");

    assertThat(
            notices.write(
                new ContractSignatureEvent.Cancelled(
                    TOKEN, ContractCancelReason.DRIVER_REFUSED, ContractRefusalReason.OTHER)))
        .containsExactly(
            cancelled(maria, "Carlos Ribeiro", "O contrato com Carlos Ribeiro foi cancelado."));
  }

  @Test
  void aContractCancelledBecauseTheFamilyContractedElsewhereTellsOnlyItsDriver() {
    stubContract();

    assertThat(
            notices.write(
                new ContractSignatureEvent.Cancelled(
                    TOKEN, ContractCancelReason.CONTRACTED_ELSEWHERE, null)))
        .containsExactly(
            cancelled(
                carlos,
                "Maria Conceição · fechou com outro motorista",
                "O contrato com Maria Conceição foi cancelado. Motivo: a família contratou outro"
                    + " motorista."));
  }

  @Test
  void aVanishedContractHasNothingToTell() {
    when(contracts.findByToken(TOKEN)).thenReturn(Optional.empty());

    assertThat(notices.write(new ContractSignatureEvent.Signed(TOKEN))).isEmpty();
  }

  private Notice cancelled(UserModel recipient, String body, String emailBody) {
    return new Notice(
        recipient, NotificationType.CONTRACT_CANCELLED, "Contrato cancelado", body, emailBody);
  }

  private void stubContract() {
    when(contracts.findByToken(TOKEN)).thenReturn(Optional.of(contract));
    when(documents.findByContractId(99L)).thenReturn(Optional.of(document));
  }
}
