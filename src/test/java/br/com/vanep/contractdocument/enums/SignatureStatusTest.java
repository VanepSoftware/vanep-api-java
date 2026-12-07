package br.com.vanep.contractdocument.enums;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class SignatureStatusTest {

  private static final Instant NOW = Instant.parse("2027-01-11T12:00:00Z");

  @Test
  void followsTheTurnsWhileTheContractAwaitsSignatures() {
    ContractDocumentModel document = new ContractDocumentModel();
    assertThat(awaiting(document)).isEqualTo(SignatureStatus.NOT_SENT);

    document.setSignatureSentAt(NOW);
    assertThat(awaiting(document)).isEqualTo(SignatureStatus.AWAITING_CLIENT);

    document.setSignatureClientSignedAt(NOW);
    assertThat(awaiting(document)).isEqualTo(SignatureStatus.AWAITING_DRIVER);

    document.setSignatureDriverSignedAt(NOW);
    assertThat(awaiting(document)).isEqualTo(SignatureStatus.FINISHING);
  }

  @Test
  void aFailedSendingIsSendFailedUntilSentOrCancelled() {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignatureSendFailureCode(SignatureSendFailureCode.INVALID_SIGNER_EMAIL);
    document.setSignatureSendFailedAt(NOW);
    assertThat(awaiting(document)).isEqualTo(SignatureStatus.SEND_FAILED);

    document.setSignatureSentAt(NOW);
    assertThat(awaiting(document)).isEqualTo(SignatureStatus.AWAITING_CLIENT);

    document.setSignatureSentAt(null);
    assertThat(SignatureStatus.deriveFrom(document, ContractStatus.CANCELLED))
        .isEqualTo(SignatureStatus.CANCELLED);
  }

  @Test
  void aCancelledContractIsCancelledEvenAfterBothSignatures() {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setSignatureFinishedAt(NOW);

    assertThat(SignatureStatus.deriveFrom(document, ContractStatus.CANCELLED))
        .isEqualTo(SignatureStatus.CANCELLED);
  }

  // The admin can move a contract to SIGNED without the provider while signing is off.
  @ParameterizedTest
  @EnumSource(
      value = ContractStatus.class,
      mode = EnumSource.Mode.EXCLUDE,
      names = {"AWAITING_SIGNATURES", "CANCELLED"})
  void everyLaterContractStatusMeansSigned(ContractStatus contractStatus) {
    assertThat(SignatureStatus.deriveFrom(new ContractDocumentModel(), contractStatus))
        .isEqualTo(SignatureStatus.SIGNED);
  }

  private SignatureStatus awaiting(ContractDocumentModel document) {
    return SignatureStatus.deriveFrom(document, ContractStatus.AWAITING_SIGNATURES);
  }
}
