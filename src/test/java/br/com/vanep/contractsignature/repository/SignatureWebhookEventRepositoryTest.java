package br.com.vanep.contractsignature.repository;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contractsignature.model.SignatureWebhookEventModel;
import br.com.vanep.signature.enums.SignatureProvider;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class SignatureWebhookEventRepositoryTest {

  private static final Instant RECEIVED_AT = Instant.parse("2027-01-11T12:00:00Z");
  private static final Instant PROCESSED_AT = Instant.parse("2027-01-11T12:00:05Z");

  @Autowired private SignatureWebhookEventRepository events;
  @Autowired private TransactionTemplate transactions;

  @Test
  void insertsTheSameEventOnlyOnce() {
    assertThat(insert("event-1", "document-1", RECEIVED_AT)).isEqualTo(1);
    assertThat(insert("event-1", "document-1", RECEIVED_AT.plusSeconds(60))).isZero();

    assertThat(events.findAll())
        .singleElement()
        .satisfies(
            event -> {
              assertThat(event.getProvider()).isEqualTo(SignatureProvider.AUTENTIQUE);
              assertThat(event.getEventId()).isEqualTo("event-1");
              assertThat(event.getEventType()).isEqualTo("signature.accepted");
              assertThat(event.getProviderDocumentId()).isEqualTo("document-1");
              assertThat(event.getReceivedAt()).isEqualTo(RECEIVED_AT);
              assertThat(event.getProcessedAt()).isNull();
            });
  }

  @Test
  void marksOnlyThePendingEventsOfTheDocumentAsProcessed() {
    insert("event-1", "document-1", RECEIVED_AT);
    insert("event-2", "document-1", RECEIVED_AT);
    insert("event-3", "document-2", RECEIVED_AT);

    assertThat(markProcessed("document-1", PROCESSED_AT)).isEqualTo(2);
    assertThat(markProcessed("document-1", PROCESSED_AT.plusSeconds(60))).isZero();

    assertThat(events.findAll())
        .filteredOn(event -> event.getProcessedAt() != null)
        .allSatisfy(event -> assertThat(event.getProcessedAt()).isEqualTo(PROCESSED_AT))
        .extracting(SignatureWebhookEventModel::getEventId)
        .containsExactlyInAnyOrder("event-1", "event-2");
  }

  private int insert(String eventId, String providerDocumentId, Instant receivedAt) {
    return transactions.execute(
        status ->
            events.insertIfAbsent(
                SignatureProvider.AUTENTIQUE,
                eventId,
                "signature.accepted",
                providerDocumentId,
                receivedAt));
  }

  private int markProcessed(String providerDocumentId, Instant processedAt) {
    return transactions.execute(
        status -> events.markProcessedByProviderDocumentId(providerDocumentId, processedAt));
  }
}
