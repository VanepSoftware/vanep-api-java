package br.com.vanep.contractsignature.handler;

import br.com.vanep.job.enums.JobType;
import br.com.vanep.signature.gateway.ContractSignatureGateway;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CancelSignatureDocumentJobHandler
    extends SignatureProviderJobHandler<CancelSignatureDocumentJobHandler.Payload> {

  // providerDocumentId is null when the answer of the creation never arrived.
  public record Payload(String providerDocumentId, String contractToken, Instant printedAt) {}

  private final ContractSignatureGateway gateway;

  public CancelSignatureDocumentJobHandler(ContractSignatureGateway gateway) {
    this.gateway = gateway;
  }

  @Override
  public JobType type() {
    return JobType.CANCEL_SIGNATURE_DOCUMENT;
  }

  @Override
  public Class<Payload> payloadType() {
    return Payload.class;
  }

  @Override
  public boolean transactional() {
    return false;
  }

  @Override
  void callProvider(Payload payload) {
    findDocumentIds(payload).forEach(id -> gateway.cancel(id));
  }

  List<String> findDocumentIds(Payload payload) {
    if (payload.providerDocumentId() != null) {
      return List.of(payload.providerDocumentId());
    }
    return gateway.findByReference(payload.contractToken(), payload.printedAt()).stream()
        .map(envelope -> envelope.providerDocumentId())
        .toList();
  }
}
