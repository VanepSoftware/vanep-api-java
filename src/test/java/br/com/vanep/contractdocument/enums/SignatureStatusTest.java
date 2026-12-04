package br.com.vanep.contractdocument.enums;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contractdocument.model.ContractDocumentModel;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class SignatureStatusTest {

  private static final Instant NOW = Instant.parse("2027-01-11T12:00:00Z");

  @Test
  void followsTheDocumentFromSendingToBothSignatures() {
    ContractDocumentModel document = new ContractDocumentModel();
    assertThat(SignatureStatus.deriveFrom(document)).isEqualTo(SignatureStatus.NOT_SENT);

    document.setSignatureSentAt(NOW);
    assertThat(SignatureStatus.deriveFrom(document)).isEqualTo(SignatureStatus.AWAITING_CLIENT);

    document.setSignatureClientSignedAt(NOW);
    assertThat(SignatureStatus.deriveFrom(document)).isEqualTo(SignatureStatus.AWAITING_DRIVER);

    document.setSignatureDriverSignedAt(NOW);
    document.setSignatureFinishedAt(NOW);
    assertThat(SignatureStatus.deriveFrom(document)).isEqualTo(SignatureStatus.SIGNED);
  }

  @Test
  void aFailedSendingIsSendFailedUntilSentOrCancelled() {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignatureSendFailureCode(SignatureSendFailureCode.INVALID_SIGNER_EMAIL);
    document.setSignatureSendFailedAt(NOW);
    assertThat(SignatureStatus.deriveFrom(document)).isEqualTo(SignatureStatus.SEND_FAILED);

    document.setSignatureSentAt(NOW);
    assertThat(SignatureStatus.deriveFrom(document)).isEqualTo(SignatureStatus.AWAITING_CLIENT);

    document.setSignatureSentAt(null);
    document.setCancelReason(ContractCancelReason.ADMIN_CANCELLED);
    assertThat(SignatureStatus.deriveFrom(document)).isEqualTo(SignatureStatus.CANCELLED);
  }

  @Test
  void aCancelledDocumentIsCancelledEvenAfterBothSignatures() {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignatureFinishedAt(NOW);
    document.setCancelReason(ContractCancelReason.SLOT_TAKEN);

    assertThat(SignatureStatus.deriveFrom(document)).isEqualTo(SignatureStatus.CANCELLED);
  }
}
