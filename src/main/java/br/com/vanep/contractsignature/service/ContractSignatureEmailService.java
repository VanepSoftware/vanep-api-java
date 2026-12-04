package br.com.vanep.contractsignature.service;

import br.com.vanep.auth.mail.MailService;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.service.ContractNoticeService.Notice;
import br.com.vanep.shared.text.PersonNames;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// Nothing is sent when the client signs: the provider already e-mails the driver on their turn.
@Service
public class ContractSignatureEmailService {

  private final MailService mail;
  private final ContractNoticeService notices;

  public ContractSignatureEmailService(MailService mail, ContractNoticeService notices) {
    this.mail = mail;
    this.notices = notices;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void sendSigned(ContractSignatureEvent.Signed event) {
    send(event, "email/contract-signed");
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void sendCancelled(ContractSignatureEvent.Cancelled event) {
    send(event, "email/contract-cancelled");
  }

  void send(ContractSignatureEvent event, String template) {
    for (Notice notice : notices.write(event)) {
      mail.send(
          notice.recipient().getEmail(),
          notice.title(),
          template,
          Map.of(
              "name",
              PersonNames.findFirstName(notice.recipient().getName()),
              "message",
              notice.body()));
    }
  }
}
