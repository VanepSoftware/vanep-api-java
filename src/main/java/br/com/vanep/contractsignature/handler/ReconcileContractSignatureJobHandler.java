package br.com.vanep.contractsignature.handler;

import br.com.vanep.contractsignature.service.ContractSignatureReconciler;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandler;
import br.com.vanep.job.handler.PermanentJobFailureException;
import br.com.vanep.signature.exception.SignatureProviderException;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class ReconcileContractSignatureJobHandler
    implements JobHandler<ReconcileContractSignatureJobHandler.Payload> {

  // Only a job asked by a failed e-mail delivery has deliveryFailedAt.
  public record Payload(String providerDocumentId, @Nullable Instant deliveryFailedAt) {

    public Payload(String providerDocumentId) {
      this(providerDocumentId, null);
    }
  }

  private final ContractSignatureReconciler reconciler;

  public ReconcileContractSignatureJobHandler(ContractSignatureReconciler reconciler) {
    this.reconciler = reconciler;
  }

  @Override
  public JobType type() {
    return JobType.RECONCILE_CONTRACT_SIGNATURE;
  }

  @Override
  public Class<Payload> payloadType() {
    return Payload.class;
  }

  @Override
  public void perform(Payload payload) {
    try {
      if (payload.deliveryFailedAt() != null) {
        reconciler.recordDeliveryFailure(payload.providerDocumentId(), payload.deliveryFailedAt());
      }
      reconciler.reconcile(payload.providerDocumentId());
    } catch (SignatureProviderException failure) {
      if (failure.isPermanent()) {
        throw new PermanentJobFailureException(failure.getMessage(), failure);
      }
      throw failure;
    }
  }
}
