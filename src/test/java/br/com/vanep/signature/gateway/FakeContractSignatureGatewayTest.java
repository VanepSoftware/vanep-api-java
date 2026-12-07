package br.com.vanep.signature.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.signature.enums.SignedFileKind;
import br.com.vanep.signature.exception.SignatureProviderException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class FakeContractSignatureGatewayTest {

  private static final Instant NOW = Instant.parse("2027-01-11T12:00:00Z");
  private static final String CLIENT = "client@example.com";
  private static final String DRIVER = "driver@example.com";

  private final FakeContractSignatureGateway gateway = new FakeContractSignatureGateway();

  @Test
  void finishesOnlyAfterEverySignerSigned() {
    String id = create().providerDocumentId();

    gateway.sign(id, CLIENT, NOW);
    assertThat(gateway.find(id).finished()).isFalse();
    assertThatThrownBy(() -> gateway.download(id, SignedFileKind.SIGNED_PDF))
        .isInstanceOf(SignatureProviderException.class);

    gateway.sign(id, DRIVER, NOW);
    assertThat(gateway.find(id).finished()).isTrue();
    assertThat(gateway.download(id, SignedFileKind.SIGNED_PDF)).isNotEmpty();
  }

  @Test
  void tellsADeletedDocumentApartFromAProviderFailure() {
    String id = create().providerDocumentId();

    gateway.delete(id);
    assertThat(gateway.find(id).deleted()).isTrue();

    gateway.failWith(SignatureProviderException.ofTransient("Provider is down", null));
    assertThatThrownBy(() -> gateway.find(id))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> assertThat(exception.isPermanent()).isFalse());

    gateway.recover();
    assertThat(gateway.find(id).deleted()).isTrue();
  }

  @Test
  void findsByReferenceAndStopsAcceptingSignaturesOnceCancelled() {
    SignatureEnvelope created = create();
    assertThat(gateway.findByReference("contract-token", NOW)).containsExactly(created);
    assertThat(gateway.findByReference("contract", NOW)).isEmpty();

    gateway.cancel(created.providerDocumentId());

    assertThat(gateway.findByReference("contract-token", NOW))
        .singleElement()
        .satisfies(envelope -> assertThat(envelope.signable()).isFalse());
  }

  @Test
  void issuesASigningLinkOnlyWhenAskedAndKeepsIt() {
    SignatureEnvelope created = create();
    String id = created.providerDocumentId();
    assertThat(created.signersInOrder()).allMatch(signer -> signer.signUrl() == null);
    String clientSignatureId = created.signersInOrder().getFirst().signatureId();

    String url = gateway.createSignUrl(id, clientSignatureId);

    assertThat(gateway.findByReference("contract-token", NOW).getFirst().signersInOrder())
        .extracting(signer -> signer.signUrl())
        .containsExactly(url, null);
    assertThatThrownBy(() -> gateway.createSignUrl(id, "unknown-signature"))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> assertThat(exception.isPermanent()).isTrue());
  }

  private SignatureEnvelope create() {
    return gateway.create(
        new SignatureRequest(
            "contract-token",
            "Contract",
            "Please sign",
            new byte[] {1},
            List.of(new Signer(CLIENT, "Client", null), new Signer(DRIVER, "Driver", null)),
            NOW));
  }
}
