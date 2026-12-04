package br.com.vanep.contractsignature.service;

import br.com.vanep.contractsignature.handler.ReconcileContractSignatureJobHandler;
import br.com.vanep.contractsignature.repository.SignatureWebhookEventRepository;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.service.JobService;
import br.com.vanep.signature.gateway.AutentiqueWebhookReader;
import br.com.vanep.signature.gateway.SignatureWebhookEvent;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignatureWebhookService {

  private static final Logger log = LoggerFactory.getLogger(SignatureWebhookService.class);

  private final AutentiqueWebhookReader reader;
  private final SignatureWebhookEventRepository webhookEvents;
  private final JobService jobs;
  private final Clock clock;

  public SignatureWebhookService(
      AutentiqueWebhookReader reader,
      SignatureWebhookEventRepository webhookEvents,
      JobService jobs,
      Clock clock) {
    this.reader = reader;
    this.webhookEvents = webhookEvents;
    this.jobs = jobs;
    this.clock = clock;
  }

  @Transactional
  public void receive(byte[] body, String signature) {
    reader.read(body, signature).ifPresent(event -> record(event));
  }

  void record(SignatureWebhookEvent event) {
    Instant now = clock.instant();
    int inserted =
        webhookEvents.insertIfAbsent(
            event.provider(), event.id(), event.type(), event.providerDocumentId(), now);
    if (inserted == 0) {
      return;
    }
    jobs.enqueue(
        JobType.RECONCILE_CONTRACT_SIGNATURE,
        new ReconcileContractSignatureJobHandler.Payload(
            event.providerDocumentId(), event.deliveryFailed() ? now : null));
    if (event.deliveryFailed()) {
      log.warn("contract_signature_delivery_failed document={}", event.providerDocumentId());
    }
  }
}
