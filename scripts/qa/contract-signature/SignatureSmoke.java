import br.com.vanep.contractdocument.service.ContractPdfService;
import br.com.vanep.signature.config.AutentiqueRestClientConfig;
import br.com.vanep.signature.enums.SignatureProvider;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.signature.gateway.AutentiqueSignatureGateway;
import br.com.vanep.signature.gateway.SignatureEnvelope;
import br.com.vanep.signature.gateway.SignatureEnvelopeState;
import br.com.vanep.signature.gateway.SignatureRequest;
import br.com.vanep.signature.gateway.Signer;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

// Sends one sandbox document through the adapter from the built jar and prints the facts qa.sh
// asserts. It always deletes what it created, also when a step fails.
public class SignatureSmoke {
  // Autentique accepts 10 requests per minute.
  private static final Duration PACE = Duration.ofSeconds(7);

  private static final AutentiqueRestClientConfig CONFIG = new AutentiqueRestClientConfig();

  public static void main(String[] args) throws Exception {
    Instant startedAt = Instant.now();
    String reference = "qa" + UUID.randomUUID().toString().replace("-", "");
    SignatureRequest request = new SignatureRequest(reference, "QA Vanep " + reference,
        "Documento de teste da Vanep. Pode ignorar.",
        new ContractPdfService().render("<html><body><p>Documento de teste</p></body></html>", startedAt),
        List.of(new Signer(System.getenv("QA_CLIENT_EMAIL"), "Responsável QA", null),
            new Signer(System.getenv("QA_DRIVER_EMAIL"), "Motorista QA", null)),
        startedAt.plus(Duration.ofDays(1)));

    try {
      createGateway("wrong-key").create(request);
      System.out.println("wrong_key=accepted");
    } catch (SignatureProviderException exception) {
      System.out.println("wrong_key=" + (exception.isPermanent() ? "permanent" : "transient"));
    }

    RestClient api = createClient(System.getenv("AUTENTIQUE_API_TOKEN"));
    AutentiqueSignatureGateway gateway = createGateway(System.getenv("AUTENTIQUE_API_TOKEN"));
    try {
      pause();
      SignatureEnvelope created = gateway.create(request);
      System.out.println("created=" + (created.provider() == SignatureProvider.AUTENTIQUE
          && created.sandbox() && created.signable()));
      System.out.println("signers_in_order=" + created.signersInOrder().stream()
          .map(SignatureEnvelope.SignerLink::email).toList()
          .equals(request.signersInOrder().stream().map(Signer::email).toList()));
      boolean links = true;
      for (SignatureEnvelope.SignerLink signer : created.signersInOrder()) {
        pause();
        links &= gateway.createSignUrl(created.providerDocumentId(), signer.signatureId())
            .startsWith("https://");
      }
      System.out.println("sign_urls=" + links);
      pause();
      SignatureEnvelopeState state = gateway.find(created.providerDocumentId());
      System.out.println("state=" + (state.signersInOrder().size() == 2 && !state.finished() && !state.deleted()));
      pause();
      gateway.cancel(created.providerDocumentId());
    } finally {
      pause();
      List<SignatureEnvelope> found = gateway.findByReference(reference, startedAt);
      System.out.println("found_by_reference=" + found.size());
      System.out.println("cancelled=" + found.stream().noneMatch(SignatureEnvelope::signable));
      for (SignatureEnvelope document : found) {
        pause();
        delete(api, document.providerDocumentId());
        pause();
        System.out.println("deleted=" + gateway.find(document.providerDocumentId()).deleted());
      }
    }
  }

  private static AutentiqueSignatureGateway createGateway(String token) {
    return new AutentiqueSignatureGateway(createClient(token),
        CONFIG.autentiqueFileRestClient(5, 30), true, false, false);
  }

  private static RestClient createClient(String token) {
    return CONFIG.autentiqueRestClient(resolveApiUrl(), token, 5, 30);
  }

  private static String resolveApiUrl() {
    String fromEnv = System.getenv("AUTENTIQUE_API_URL");
    if (fromEnv != null && !fromEnv.isBlank()) {
      return fromEnv;
    }
    try (InputStream stream = SignatureSmoke.class.getResourceAsStream("/application.properties")) {
      Properties properties = new Properties();
      properties.load(stream);
      String value = properties.getProperty("vanep.signature.autentique.api-url", "");
      int colon = value.indexOf(':');
      if (value.startsWith("${") && value.endsWith("}") && colon > 0) {
        return value.substring(colon + 1, value.length() - 1);
      }
      return value;
    } catch (IOException ex) {
      throw new IllegalStateException("Could not resolve AUTENTIQUE_API_URL", ex);
    }
  }

  private static void delete(RestClient api, String documentId) {
    api.post().contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("query", "mutation ($id: UUID!) { deleteDocument(id: $id) }",
            "variables", Map.of("id", documentId)))
        .retrieve().toBodilessEntity();
  }

  private static void pause() throws InterruptedException {
    Thread.sleep(PACE);
  }
}
