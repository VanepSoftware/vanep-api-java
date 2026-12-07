package br.com.vanep.contractdocument.listener;

import br.com.vanep.contractdocument.event.ContractDocumentEvent;
import br.com.vanep.contractsignature.service.ContractSignatureService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ContractSignatureDispatchListener {

  private final ContractSignatureService signatures;

  public ContractSignatureDispatchListener(ContractSignatureService signatures) {
    this.signatures = signatures;
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void requestSending(ContractDocumentEvent.Ready event) {
    signatures.requestSending(event.contractToken());
  }
}
