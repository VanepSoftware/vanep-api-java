package br.com.vanep.contractsignature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

import br.com.vanep.auth.mail.MailService;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractsignature.service.ContractCancellationService;
import br.com.vanep.contractsignature.service.ContractNoticeService;
import br.com.vanep.contractsignature.service.ContractSignatureReconciler;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.model.NotificationModel;
import br.com.vanep.notification.repository.NotificationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

class ContractSignatureNotificationTest extends SignatureFlowTestBase {

  private final Instant signedAt = Instant.now().minus(Duration.ofMinutes(10));

  @Autowired private ContractSignatureReconciler reconciler;
  @Autowired private ContractCancellationService cancellations;
  @Autowired private NotificationRepository notifications;
  @Autowired private SpringTemplateEngine templates;
  @MockitoSpyBean private MailService mail;
  @MockitoSpyBean private ContractNoticeService contractNotices;

  @BeforeEach
  void send() {
    sendContract();
  }

  @Test
  void theDriverGetsOnePushAndNoEmailWhenTheClientSigns() {
    signAsClient(signedAt);

    reconcileTwice();

    assertThat(findNotifications(NotificationType.CONTRACT_AWAITING_DRIVER_SIGNATURE))
        .singleElement()
        .satisfies(
            notification -> {
              assertThat(notification.getUserId()).isEqualTo(carlos.getUser().getId());
              assertThat(notification.getData()).isEqualTo(expectedData());
              assertThat(notification.getBody()).startsWith("Ana Souza assinou").contains("Lucas");
              assertThat(countPushJobs(notification)).isOne();
            });
    assertThat(findEmails()).isEmpty();
  }

  @Test
  void bothPartiesGetOnePushAndOneEmailWhenTheContractIsSigned() {
    signAsClient(signedAt);
    signAsDriver(signedAt);

    reconcileTwice();
    reconcileTwice();

    assertThat(findNotifications(NotificationType.CONTRACT_AWAITING_DRIVER_SIGNATURE)).isEmpty();
    assertBothPartiesWereTold(
        NotificationType.CONTRACT_SIGNED, "Contrato assinado", "email/contract-signed");
  }

  // Whoever refused did it in the app: only the other party is told, and never the note.
  @Test
  void onlyTheDriverIsToldOfTheClientsRefusalAndNeverTheNote() {
    cancel(ContractCancelReason.CLIENT_REFUSED, ContractRefusalReason.OTHER, "A private note");

    reconcileTwice();

    assertThat(findNotifications(NotificationType.CONTRACT_CANCELLED))
        .singleElement()
        .satisfies(
            notification -> {
              assertThat(notification.getUserId()).isEqualTo(carlos.getUser().getId());
              assertThat(notification.getBody())
                  .isEqualTo("O contrato com Ana Souza foi cancelado.");
              assertThat(countPushJobs(notification)).isOne();
            });
    assertThat(findEmails())
        .extracting(email -> email.get("to"))
        .containsExactly("carlos@vanep.com");
    assertThat(findEmails().toString() + findNotifications(NotificationType.CONTRACT_CANCELLED))
        .doesNotContain("A private note");
  }

  @Test
  void bothPartiesGetOnePushAndOneEmailWhenTheDeadlinePasses() {
    cancel(ContractCancelReason.SIGNATURE_EXPIRED, null, null);

    reconcileTwice();

    assertBothPartiesWereTold(
        NotificationType.CONTRACT_CANCELLED, "Contrato cancelado", "email/contract-cancelled");
  }

  @Test
  void aFailingEmailDoesNotUndoTheSignature() {
    doThrow(new IllegalStateException("Queue down")).when(mail).send(any(), any(), any(), any());
    signAsClient(signedAt);
    signAsDriver(signedAt);

    reconcileTwice();

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
  }

  @Test
  void oneFailingRecipientEmailDoesNotStopTheOtherRecipient() {
    doThrow(new IllegalStateException("First recipient failed"))
        .when(mail)
        .send(eq("ana@vanep.com"), any(), any(), any());
    signAsClient(signedAt);
    signAsDriver(signedAt);

    reconcileTwice();

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
    assertThat(findEmails())
        .extracting(email -> email.get("to"))
        .containsExactly("carlos@vanep.com");
  }

  @Test
  void aNoticeFormattingErrorDoesNotRollBackTheSignature() {
    doThrow(new IllegalStateException("Missing message key")).when(contractNotices).write(any());
    signAsClient(signedAt);
    signAsDriver(signedAt);

    reconcileTwice();

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
    assertThat(findNotifications(NotificationType.CONTRACT_SIGNED)).isEmpty();
  }

  private Map<String, String> expectedData() {
    return Map.of(
        "contractToken",
        contractToken,
        "deeplink",
        "http://localhost:3000/deeplink/contratos/" + contractToken);
  }

  private void assertBothPartiesWereTold(NotificationType type, String title, String template) {
    List<NotificationModel> told = findNotifications(type);
    assertThat(told)
        .extracting(notification -> notification.getUserId())
        .containsExactlyInAnyOrder(ana.getUser().getId(), carlos.getUser().getId());
    assertThat(told)
        .allSatisfy(
            notification -> {
              assertThat(notification.getData()).isEqualTo(expectedData());
              assertThat(countPushJobs(notification)).isOne();
            });
    assertThat(findEmails())
        .extracting(email -> email.get("to"))
        .containsExactlyInAnyOrder("ana@vanep.com", "carlos@vanep.com");
    assertThat(findEmails())
        .allSatisfy(
            email -> {
              assertThat(email).containsEntry("subject", title).containsEntry("template", template);
              assertThat(render(email))
                  .containsAnyOf(told.getFirst().getBody(), told.getLast().getBody())
                  .contains(
                      "Olá, " + (email.get("to").equals("ana@vanep.com") ? "Ana!" : "Carlos!"))
                  .contains("/deeplink/contratos/" + contractToken)
                  .doesNotContainIgnoringCase("autentique");
            });
  }

  private void reconcileTwice() {
    reconciler.reconcile(findProviderId(contractToken));
    reconciler.reconcile(findProviderId(contractToken));
  }

  private void cancel(
      ContractCancelReason reason, ContractRefusalReason refusalReason, String note) {
    transaction.executeWithoutResult(
        status ->
            cancellations.cancel(
                documents.lockByContractToken(contractToken).orElseThrow(),
                reason,
                refusalReason,
                note));
  }

  private List<NotificationModel> findNotifications(NotificationType type) {
    return notifications.findAll().stream()
        .filter(notification -> notification.getType() == type)
        .toList();
  }

  private long countPushJobs(NotificationModel notification) {
    return findJobs(JobType.SEND_PUSH).stream()
        .filter(job -> notification.getToken().equals(job.getPayload().get("notificationToken")))
        .count();
  }

  private List<Map<String, Object>> findEmails() {
    return findJobs(JobType.SEND_EMAIL).stream()
        .map(job -> job.getPayload())
        .filter(email -> email.get("template").toString().startsWith("email/contract-"))
        .toList();
  }

  @SuppressWarnings("unchecked")
  private String render(Map<String, Object> email) {
    Context context = new Context(Locale.forLanguageTag("pt-BR"));
    context.setVariables((Map<String, Object>) email.get("variables"));
    return templates.process(email.get("template").toString(), context);
  }
}
