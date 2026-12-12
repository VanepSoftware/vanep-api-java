package br.com.vanep.signature.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.shared.error.ApiProblemException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class AutentiqueWebhookReaderTest {

  private static final byte[] BODY =
      event("signature.accepted", "\"object\": \"signature\", \"document\": \"doc-1\"");
  private static final String WRONG_SIGNATURE = "0".repeat(64);

  private final MockEnvironment environment = new MockEnvironment();

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "not-hexadecimal"})
  void aMissingOrWrongSignatureIsUnauthorized(String signature) {
    AutentiqueWebhookReader reader = createReader("first-secret,second-secret", true);

    assertThatThrownBy(() -> reader.read(BODY, signature))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            problem -> assertThat(problem.getStatusCode().value()).isEqualTo(401));
    assertThatThrownBy(() -> reader.read(BODY, WRONG_SIGNATURE))
        .isInstanceOf(ApiProblemException.class);
  }

  @Test
  void withoutSecretsAnUnsignedEventIsRead() {
    assertThat(createReader("", true).read(BODY, null))
        .get()
        .extracting(event -> event.providerDocumentId())
        .isEqualTo("doc-1");
  }

  @Test
  void productionWithoutSecretsAcceptsNoEvent() {
    environment.setActiveProfiles("prod");

    assertThatThrownBy(() -> createReader("", false).read(BODY, null))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            problem -> assertThat(problem.getStatusCode().value()).isEqualTo(401));
  }

  @Test
  void aDocumentEventFromTheOtherEnvironmentIsIgnored() {
    byte[] finished =
        event(
            "document.finished", "\"object\": \"document\", \"id\": \"doc-1\", \"sandbox\": true");

    assertThat(createReader("", true).read(finished, null)).isPresent();
    assertThat(createReader("", false).read(finished, null)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"signature.viewed", "document.created", "member.created"})
  void otherEventTypesAreIgnored(String type) {
    assertThat(createReader("", true).read(event(type, "\"document\": \"doc-1\""), null)).isEmpty();
  }

  @Test
  void anEventWithoutItsDocumentIsIgnoredAndABrokenBodyIsABadRequest() {
    AutentiqueWebhookReader reader = createReader("", true);

    assertThat(reader.read(event("signature.accepted", "\"object\": \"signature\""), null))
        .isEmpty();
    assertThat(reader.read("{}".getBytes(StandardCharsets.UTF_8), null)).isEmpty();
    assertThatThrownBy(() -> reader.read("<html>".getBytes(StandardCharsets.UTF_8), null))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            problem -> assertThat(problem.getCode()).isEqualTo("request.body_unreadable"));
  }

  @Test
  void readsRejectedEventAndRejectsOversizedIdsOrBody() {
    AutentiqueWebhookReader reader = createReader("", true);

    assertThat(
            reader.read(
                event("signature.rejected", "\"object\": \"signature\", \"document\": \"doc-1\""),
                null))
        .get()
        .extracting(event -> event.type())
        .isEqualTo("signature.rejected");

    byte[] oversizedEventId =
        ("{\"event\": {\"id\": \""
                + "e".repeat(65)
                + "\", \"type\": \"signature.accepted\", \"data\": {\"document\": \"doc-1\"}}}")
            .getBytes(StandardCharsets.UTF_8);
    assertThatThrownBy(() -> reader.read(oversizedEventId, null))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            problem -> assertThat(problem.getStatusCode().value()).isEqualTo(400));

    byte[] oversizedDocumentId =
        event("signature.accepted", "\"document\": \"" + "d".repeat(65) + "\"");
    assertThatThrownBy(() -> reader.read(oversizedDocumentId, null))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            problem -> assertThat(problem.getStatusCode().value()).isEqualTo(400));

    byte[] oversizedBody = new byte[262_145];
    assertThatThrownBy(() -> reader.read(oversizedBody, null))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            problem -> assertThat(problem.getStatusCode().value()).isEqualTo(400));
  }

  private static byte[] event(String type, String data) {
    return "{\"event\": {\"id\": \"event-1\", \"type\": \"%s\", \"data\": {%s}}}"
        .formatted(type, data)
        .getBytes(StandardCharsets.UTF_8);
  }

  private AutentiqueWebhookReader createReader(String secrets, boolean sandbox) {
    return new AutentiqueWebhookReader(
        environment,
        JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build(),
        secrets,
        sandbox);
  }
}
