package br.com.vanep.contractsignature.service;

import br.com.vanep.auth.mail.MailService;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.shared.deeplink.Deeplinks;
import br.com.vanep.shared.text.PersonNames;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

// Nothing is sent when the client signs: the provider already e-mails the driver on their turn.
@Service
public class ContractSignatureEmailService {

  private static final Logger log = LoggerFactory.getLogger(ContractSignatureEmailService.class);

  record RecipientEmail(
      String recipientToken, String email, String firstName, String title, String body) {}

  private final MailService mail;
  private final ContractNoticeService notices;
  private final Deeplinks deeplinks;
  private final TransactionTemplate ownTransaction;
  private final TransactionTemplate readTransaction;

  public ContractSignatureEmailService(
      MailService mail,
      ContractNoticeService notices,
      PlatformTransactionManager transactionManager,
      Deeplinks deeplinks) {
    this.mail = mail;
    this.notices = notices;
    this.deeplinks = deeplinks;
    this.ownTransaction = new TransactionTemplate(transactionManager);
    this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.readTransaction = new TransactionTemplate(transactionManager);
    this.readTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.readTransaction.setReadOnly(true);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void sendSigned(ContractSignatureEvent.Signed event) {
    send(event, "email/contract-signed");
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void sendCancelled(ContractSignatureEvent.Cancelled event) {
    send(event, "email/contract-cancelled");
  }

  void send(ContractSignatureEvent event, String template) {
    List<RecipientEmail> recipients = readRecipients(event);
    for (RecipientEmail recipient : recipients) {
      enqueueOne(event.contractToken(), template, recipient);
    }
  }

  List<RecipientEmail> readRecipients(ContractSignatureEvent event) {
    try {
      List<RecipientEmail> recipients =
          readTransaction.execute(
              status ->
                  notices.write(event).stream()
                      .map(
                          notice ->
                              new RecipientEmail(
                                  notice.recipient().getToken(),
                                  notice.recipient().getEmail(),
                                  PersonNames.findFirstName(notice.recipient().getName()),
                                  notice.title(),
                                  notice.emailBody() != null ? notice.emailBody() : notice.body()))
                      .toList());
      return recipients == null ? List.of() : recipients;
    } catch (RuntimeException failure) {
      log.error(
          "Could not format contract signature e-mail for {}.", event.contractToken(), failure);
      return List.of();
    }
  }

  void enqueueOne(String contractToken, String template, RecipientEmail recipient) {
    try {
      ownTransaction.executeWithoutResult(
          status ->
              mail.send(
                  recipient.email(),
                  recipient.title(),
                  template,
                  Map.of(
                      "name",
                      recipient.firstName(),
                      "message",
                      recipient.body(),
                      Deeplinks.DATA_KEY,
                      deeplinks.contract(contractToken))));
    } catch (RuntimeException failure) {
      log.error(
          "Could not enqueue contract signature e-mail for contract={} recipient={}.",
          contractToken,
          recipient.recipientToken(),
          failure);
    }
  }
}
