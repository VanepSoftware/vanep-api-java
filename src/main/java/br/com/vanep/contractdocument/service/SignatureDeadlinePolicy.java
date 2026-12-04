package br.com.vanep.contractdocument.service;

import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import java.time.Duration;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class SignatureDeadlinePolicy {

  private final Duration deadline;

  public SignatureDeadlinePolicy(@Value("${vanep.signature.deadline}") Duration deadline) {
    this.deadline = deadline;
  }

  // Each party has the whole deadline from the moment their turn starts.
  public @Nullable Instant findTurnDeadline(
      ContractDocumentModel document, SignatureStatus status) {
    return switch (status) {
      case AWAITING_CLIENT -> document.getSignatureSentAt().plus(deadline);
      case AWAITING_DRIVER -> document.getSignatureClientSignedAt().plus(deadline);
      case NOT_SENT, SEND_FAILED, SIGNED, CANCELLED -> null;
    };
  }

  // Enough for both turns: at the provider it is only a safety net, Vanep enforces each turn.
  public Instant findProviderDeadline(Instant sentAt) {
    return sentAt.plus(deadline.multipliedBy(2));
  }
}
