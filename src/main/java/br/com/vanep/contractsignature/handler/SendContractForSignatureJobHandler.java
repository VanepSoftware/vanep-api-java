package br.com.vanep.contractsignature.handler;

import br.com.vanep.contractsignature.service.ContractSignatureService;
import br.com.vanep.job.enums.JobType;
import org.springframework.stereotype.Component;

@Component
public class SendContractForSignatureJobHandler
    extends SignatureProviderJobHandler<SendContractForSignatureJobHandler.Payload> {

  public record Payload(String contractToken) {}

  private final ContractSignatureService signatures;

  public SendContractForSignatureJobHandler(ContractSignatureService signatures) {
    this.signatures = signatures;
  }

  @Override
  public JobType type() {
    return JobType.SEND_CONTRACT_FOR_SIGNATURE;
  }

  @Override
  public Class<Payload> payloadType() {
    return Payload.class;
  }

  @Override
  void callProvider(Payload payload) {
    signatures.send(payload.contractToken());
  }
}
