package br.com.vanep.contractsignature.handler;

import br.com.vanep.contractsignature.service.ContractSignatureReconciler;
import br.com.vanep.job.enums.JobType;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class ReconcileContractSignatureJobHandler
    extends SignatureProviderJobHandler<ReconcileContractSignatureJobHandler.Payload> {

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
  void callProvider(Payload payload) {
    if (payload.deliveryFailedAt() != null) {
      reconciler.recordDeliveryFailure(payload.providerDocumentId(), payload.deliveryFailedAt());
    }
    reconciler.reconcile(payload.providerDocumentId());
  }
}
