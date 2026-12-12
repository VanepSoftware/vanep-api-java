package br.com.vanep.contractsignature.model;

import br.com.vanep.signature.enums.SignatureProvider;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(
    name = "signature_webhook_event",
    uniqueConstraints =
        @UniqueConstraint(
            name = "signature_webhook_event_key",
            columnNames = {"provider", "event_id"}))
@Getter
@Setter
public class SignatureWebhookEventModel {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private SignatureProvider provider;

  @Column(name = "event_id", nullable = false, length = 64)
  private String eventId;

  @Column(name = "event_type", nullable = false, length = 48)
  private String eventType;

  @Column(name = "provider_document_id", nullable = false, length = 64)
  private String providerDocumentId;

  @Column(name = "received_at", nullable = false)
  private Instant receivedAt;

  @Column(name = "processed_at")
  private Instant processedAt;
}
