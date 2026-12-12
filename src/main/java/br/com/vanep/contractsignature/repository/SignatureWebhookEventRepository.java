package br.com.vanep.contractsignature.repository;

import br.com.vanep.contractsignature.model.SignatureWebhookEventModel;
import br.com.vanep.signature.enums.SignatureProvider;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SignatureWebhookEventRepository
    extends JpaRepository<SignatureWebhookEventModel, Long> {

  // No conflict target: H2 rejects it, and (provider, event_id) is the only key that can conflict.
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          """
          INSERT INTO signature_webhook_event
            (provider, event_id, event_type, provider_document_id, received_at)
          VALUES (:#{#provider.name()}, :eventId, :eventType, :providerDocumentId, :receivedAt)
          ON CONFLICT DO NOTHING
          """,
      nativeQuery = true)
  int insertIfAbsent(
      SignatureProvider provider,
      String eventId,
      String eventType,
      String providerDocumentId,
      Instant receivedAt);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update SignatureWebhookEventModel event
      set event.processedAt = :processedAt
      where event.providerDocumentId = :providerDocumentId and event.processedAt is null
      """)
  int markProcessedByProviderDocumentId(String providerDocumentId, Instant processedAt);
}
