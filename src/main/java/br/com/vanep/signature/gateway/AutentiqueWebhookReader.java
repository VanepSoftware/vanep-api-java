package br.com.vanep.signature.gateway;

import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.signature.enums.SignatureProvider;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class AutentiqueWebhookReader {

  private static final String HMAC_ALGORITHM = "HmacSHA256";
  private static final String DELIVERY_FAILED = "signature.delivery_failed";
  private static final int MAX_BODY_BYTES = 262_144;
  private static final int MAX_ID_LENGTH = 64;
  private static final Set<String> EVENT_TYPES =
      Set.of("signature.accepted", "signature.rejected", "document.finished", DELIVERY_FAILED);

  private final JsonMapper jsonMapper;
  private final List<String> secrets;
  private final boolean sandbox;
  private final boolean production;

  public AutentiqueWebhookReader(
      Environment environment,
      JsonMapper jsonMapper,
      @Value("${vanep.signature.autentique.webhook-secrets}") String secrets,
      @Value("${vanep.signature.autentique.sandbox}") boolean sandbox) {
    this.jsonMapper = jsonMapper;
    this.secrets =
        Arrays.stream(secrets.split(","))
            .map(secret -> secret.strip())
            .filter(secret -> !secret.isEmpty())
            .toList();
    this.sandbox = sandbox;
    this.production = environment.acceptsProfiles(Profiles.of("prod"));
  }

  // Empty when the event is not for this environment. The body carries the CPF, IP and place of
  // whoever signs, so only the fields below leave this class (LGPD).
  public Optional<SignatureWebhookEvent> read(byte[] body, String signature) {
    ensureAuthentic(body, signature);
    if (body.length > MAX_BODY_BYTES) {
      throw ApiProblemException.badRequest("request.body_unreadable");
    }
    JsonNode event = parse(body).path("event");
    JsonNode data = event.path("data");
    String id = event.path("id").asString("");
    String type = event.path("type").asString("");
    String documentId = findDocumentId(data);
    if (!EVENT_TYPES.contains(type)
        || id.isEmpty()
        || documentId.isEmpty()
        || data.path("sandbox").asBoolean(sandbox) != sandbox) {
      return Optional.empty();
    }
    if (id.length() > MAX_ID_LENGTH || documentId.length() > MAX_ID_LENGTH) {
      throw ApiProblemException.badRequest("request.body_unreadable");
    }
    return Optional.of(
        new SignatureWebhookEvent(
            SignatureProvider.AUTENTIQUE, id, type, documentId, type.equals(DELIVERY_FAILED)));
  }

  // Production may run without a secret while signing is off, and then no event is authentic.
  void ensureAuthentic(byte[] body, String signature) {
    if (secrets.isEmpty() && !production) {
      return;
    }
    byte[] received = String.valueOf(signature).getBytes(StandardCharsets.UTF_8);
    if (secrets.stream()
        .noneMatch(secret -> MessageDigest.isEqual(calculateSignature(body, secret), received))) {
      throw ApiProblemException.of(HttpStatus.UNAUTHORIZED, "webhook.signature.invalid");
    }
  }

  byte[] calculateSignature(byte[] body, String secret) {
    try {
      Mac mac = Mac.getInstance(HMAC_ALGORITHM);
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
      return HexFormat.of().formatHex(mac.doFinal(body)).getBytes(StandardCharsets.UTF_8);
    } catch (GeneralSecurityException unavailable) {
      throw new IllegalStateException(unavailable);
    }
  }

  // The parser's message may quote the body, so it is not kept as the cause.
  JsonNode parse(byte[] body) {
    try {
      return jsonMapper.readTree(body);
    } catch (JacksonException unreadable) {
      throw ApiProblemException.badRequest("request.body_unreadable");
    }
  }

  String findDocumentId(JsonNode data) {
    String field = data.path("object").asString("").equals("document") ? "id" : "document";
    return data.path(field).asString("");
  }
}
