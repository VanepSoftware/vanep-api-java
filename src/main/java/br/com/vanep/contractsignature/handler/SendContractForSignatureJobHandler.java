package br.com.vanep.contractsignature.handler;

import br.com.vanep.contractsignature.service.ContractSignatureService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandler;
import br.com.vanep.job.handler.PermanentJobFailureException;
import br.com.vanep.signature.exception.SignatureProviderException;
import org.springframework.stereotype.Component;

@Component
public class SendContractForSignatureJobHandler
    implements JobHandler<SendContractForSignatureJobHandler.Payload> {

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
  public void perform(Payload payload) {
    try {
      signatures.send(payload.contractToken());
    } catch (SignatureProviderException failure) {
      if (failure.isPermanent()) {
        throw new PermanentJobFailureException(failure.getMessage(), failure);
      }
      throw failure;
    }
  }
}
