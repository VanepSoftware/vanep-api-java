package br.com.vanep.signature.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import br.com.vanep.signature.enums.SignatureProvider;
import br.com.vanep.signature.enums.SignatureProviderErrorCode;
import br.com.vanep.signature.enums.SignedFileKind;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.signature.gateway.SignatureEnvelope.SignerLink;
import br.com.vanep.signature.gateway.SignatureEnvelopeState.SignerState;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AutentiqueSignatureGatewayTest {

  private static final String API_URL = "https://autentique.test.invalid/graphql";
  private static final String REFERENCE = "qacontracttoken0000000001";
  private static final String DOCUMENT_ID = "provider-document-1";
  private static final Instant READY_AT = Instant.parse("2026-12-04T05:55:00Z");
  private static final Instant DEADLINE = Instant.parse("2026-12-08T05:56:01Z");

  private RestClient apiClient;
  private RestClient fileClient;
  private MockRestServiceServer api;
  private MockRestServiceServer files;
  private AutentiqueSignatureGateway gateway;

  @BeforeEach
  void setUp() {
    RestClient.Builder apiBuilder = RestClient.builder().baseUrl(API_URL);
    api = MockRestServiceServer.bindTo(apiBuilder).build();
    apiClient = apiBuilder.build();
    RestClient.Builder fileBuilder = RestClient.builder();
    files = MockRestServiceServer.bindTo(fileBuilder).build();
    fileClient = fileBuilder.build();
    gateway = createGateway(true, false, false);
  }

  @Test
  void createSendsThePdfWithTheClientBeforeTheDriverReachedOnlyByEmail() throws IOException {
    AtomicReference<String> body = captureBodyAndRespond("create-document");

    gateway.create(request());

    assertThat(body.get())
        .contains("name=\"map\"", "{\"0\":[\"variables.file\"]}")
        .contains("name=\"0\"; filename=\"contract.pdf\"", "Content-Type: application/pdf")
        .contains("%PDF-contract");
    JsonNode variables = readOperations(body.get()).get("variables");
    assertThat(variables)
        .isEqualTo(
            readJson(
                """
                {
                  "sandbox": true,
                  "document": {
                    "name": "Contrato nº qacontracttoken0000000001 — João e Conceição",
                    "message": "Assine o contrato",
                    "sortable": true,
                    "refusable": false,
                    "qualified": false,
                    "deadline_at": "2026-12-08T05:56:01.000Z"
                  },
                  "signers": [
                    {"email": "client@example.com", "action": "SIGN"},
                    {"email": "driver@example.com", "action": "SIGN"}
                  ],
                  "file": null
                }
                """));
  }

  @Test
  void createAsksForTheCpfAndFullScrollingOnlyWhenSwitchedOn() throws IOException {
    gateway = createGateway(false, true, true);
    AtomicReference<String> body = captureBodyAndRespond("create-document");

    gateway.create(request());

    JsonNode variables = readOperations(body.get()).get("variables");
    assertThat(variables.get("sandbox").asBoolean()).isFalse();
    assertThat(variables.at("/document/scrolling_required").asBoolean()).isTrue();
    assertThat(variables.at("/signers/0/configs/cpf").asString()).isEqualTo("11144477735");
    assertThat(variables.at("/signers/1/configs/cpf").asString()).isEqualTo("52998224725");
  }

  @Test
  void createReadsTheSignersInOrderLeavingOutTheAccountOwner() throws IOException {
    respondWith("create-document");

    SignatureEnvelope envelope = gateway.create(request());

    assertThat(envelope.provider()).isEqualTo(SignatureProvider.AUTENTIQUE);
    assertThat(envelope.providerDocumentId()).isEqualTo(DOCUMENT_ID);
    assertThat(envelope.sandbox()).isTrue();
    assertThat(envelope.signersInOrder())
        .containsExactly(
            new SignerLink("client@example.com", "client-signature", null),
            new SignerLink("driver@example.com", "driver-signature", null));
  }

  @Test
  void createRefusesANameTheDocumentCouldNotBeFoundByLater() {
    SignatureRequest unnamed =
        new SignatureRequest(
            REFERENCE, "Contrato", "Assine", new byte[] {1}, request().signersInOrder(), DEADLINE);

    assertFailure(() -> gateway.create(unnamed), true, SignatureProviderErrorCode.REJECTED);
    api.verify();
  }

  @Test
  void findByReferenceMatchesReferencesWithHyphensAndUnderscores() {
    String token = "contract-token_42";
    respondWithJson(
        documentsPage(false, document("a", "Contrato " + token, "2026-12-04T06:00:00Z")));

    assertThat(gateway.findByReference(token, READY_AT))
        .extracting(SignatureEnvelope::providerDocumentId)
        .containsExactly("a");
  }

  @Test
  void createWithRequireCpfRefusesANullCpfAsPermanent() {
    gateway = createGateway(true, true, false);
    SignatureRequest missingCpf =
        new SignatureRequest(
            REFERENCE,
            "Contrato " + REFERENCE,
            "Assine",
            new byte[] {1},
            List.of(new Signer("client@example.com", "Maria", null)),
            DEADLINE);

    assertFailure(() -> gateway.create(missingCpf), true, SignatureProviderErrorCode.REJECTED);
  }

  @Test
  void createSignUrlAsksForTheLinkOfOneSignature() throws IOException {
    expectCall()
        .andExpect(jsonPath("$.variables.id").value("client-signature"))
        .andRespond(withSuccess(fixture("create-link"), MediaType.APPLICATION_JSON));

    assertThat(gateway.createSignUrl(DOCUMENT_ID, "client-signature"))
        .isEqualTo("https://assina.ae/client");
  }

  @Test
  void findByReferenceReturnsTheLinksThatExistAndNullForTheMissingOnes() throws IOException {
    expectCall()
        .andExpect(jsonPath("$.variables.showSandbox").value(true))
        .andExpect(jsonPath("$.variables.page").value(1))
        .andRespond(withSuccess(fixture("documents"), MediaType.APPLICATION_JSON));

    assertThat(gateway.findByReference(REFERENCE, READY_AT))
        .singleElement()
        .satisfies(
            envelope ->
                assertThat(envelope.signersInOrder())
                    .extracting(SignerLink::signUrl)
                    .containsExactly("https://assina.ae/client", null));
  }

  @ParameterizedTest
  @ValueSource(strings = {"qacontracttoken000000000", "acontracttoken0000000001", "João"})
  void findByReferenceNeverMatchesPartOfTheTokenOrAPersonName(String reference) throws IOException {
    respondWith("documents");

    assertThat(gateway.findByReference(reference, READY_AT)).isEmpty();
  }

  @Test
  void findByReferenceLeavesSandboxDocumentsOutWhenSandboxIsOff() {
    gateway = createGateway(false, false, false);
    expectCall()
        .andExpect(jsonPath("$.variables.showSandbox").value(false))
        .andRespond(withSuccess(documentsPage(false), MediaType.APPLICATION_JSON));

    assertThat(gateway.findByReference(REFERENCE, READY_AT)).isEmpty();
  }

  @Test
  void findByReferenceReadsPagesUntilOneHourBeforeThePdfWasReady() {
    respondWithJson(documentsPage(true, document("a", REFERENCE, "2026-12-04T06:00:00.000000Z")));
    respondWithJson(documentsPage(true, document("b", "other", "2026-12-04T04:55:00.000000Z")));
    respondWithJson(documentsPage(true, document("c", "other", "2026-12-04T04:54:59.000000Z")));

    assertThat(gateway.findByReference(REFERENCE, READY_AT))
        .extracting(SignatureEnvelope::providerDocumentId)
        .containsExactly("a");
    api.verify();
  }

  @Test
  void findByReferenceCountsADocumentThatMovedToTheNextPageOnce() {
    String repeated = document("a", REFERENCE, "2026-12-04T06:00:00.000000Z");
    respondWithJson(documentsPage(true, repeated));
    respondWithJson(documentsPage(false, repeated));

    assertThat(gateway.findByReference(REFERENCE, READY_AT)).hasSize(1);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"errors\": [{\"message\": \"Internal server error\"}], \"data\": null}",
        "{\"data\": {\"documents\": null}}",
        "{\"data\": {\"documents\": {\"data\": []}}}",
        "{\"data\": {\"documents\": {\"has_more_pages\": true, \"data\": []}}}"
      })
  void anIncompleteLookupFailsTransiently(String secondPage) {
    respondWithJson(documentsPage(true, document("a", REFERENCE, "2026-12-04T06:00:00.000000Z")));
    respondWithJson(secondPage);

    assertFailure(
        () -> gateway.findByReference(REFERENCE, READY_AT),
        false,
        SignatureProviderErrorCode.UNAVAILABLE);
  }

  @Test
  void aLookupGraphQlErrorPreservesItsMessageWhileFailingTransiently() {
    respondWithJson(
        "{\"errors\": [{\"message\": \"Internal server error\", \"extensions\": {\"code\": \"E500\"}}], \"data\": null}");

    assertThatThrownBy(() -> gateway.findByReference(REFERENCE, READY_AT))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> {
              assertThat(exception.isPermanent()).isFalse();
              assertThat(exception.errorCode()).isEqualTo(SignatureProviderErrorCode.UNAVAILABLE);
              assertThat(exception.getMessage()).contains("Internal server error").contains("E500");
            });
  }

  @Test
  void findReadsWhoSignedAndWhetherEveryoneDid() throws IOException {
    respondWith("document-pending");
    SignatureEnvelopeState pending = gateway.find(DOCUMENT_ID);
    assertThat(pending.finished()).isFalse();
    assertThat(pending.deleted()).isFalse();

    respondAfterReset("document-signed");
    SignatureEnvelopeState signed = gateway.find(DOCUMENT_ID);
    assertThat(signed.finished()).isTrue();
    assertThat(signed.signersInOrder())
        .containsExactly(
            new SignerState("client-signature", Instant.parse("2026-12-04T06:10:00Z"), null),
            new SignerState("driver-signature", Instant.parse("2026-12-04T06:20:00Z"), null));
  }

  @Test
  void aDocumentThatDoesNotExistIsAnAnswerAndNotAFailure() throws IOException {
    respondWith("document-not-found");

    assertThat(gateway.find(DOCUMENT_ID)).isEqualTo(SignatureEnvelopeState.ofDeleted());

    api.reset();
    respondWithJson(
        "{\"errors\": [{\"message\": \"other_error\"}, {\"message\": \"document_not_found\"}], \"data\": null}");
    assertThat(gateway.find(DOCUMENT_ID)).isEqualTo(SignatureEnvelopeState.ofDeleted());
  }

  @Test
  void incompleteDocumentPayloadsFailTransientlyInsteadOfThrowingNpe() {
    respondWithJson(
        "{\"data\": {\"document\": {\"id\": \""
            + DOCUMENT_ID
            + "\", \"signatures\": null, \"sandbox\": null}}}");
    SignatureEnvelopeState state = gateway.find(DOCUMENT_ID);
    assertThat(state.signersInOrder()).isEmpty();
    assertThat(state.finished()).isFalse();

    api.reset();
    respondWithJson(
        "{\"data\": {\"document\": {\"id\": \""
            + DOCUMENT_ID
            + "\", \"signatures\": [{\"public_id\": \"s1\", \"action\": {\"name\": \"SIGN\"}, \"signed\": {}}]}}}");
    assertThat(gateway.find(DOCUMENT_ID).finished()).isFalse();

    api.reset();
    respondWithJson(
        "{\"data\": {\"createDocument\": {\"id\": \""
            + DOCUMENT_ID
            + "\", \"name\": \"Contrato "
            + REFERENCE
            + "\", \"sandbox\": null, \"signatures\": null}}}");
    assertFailure(() -> gateway.create(request()), false, SignatureProviderErrorCode.UNAVAILABLE);

    api.reset();
    respondWithJson(
        "{\"data\": {\"documents\": {\"has_more_pages\": true, \"data\": [{\"id\": \"a\", \"name\": null, \"created_at\": null}]}}}");
    assertFailure(
        () -> gateway.findByReference(REFERENCE, READY_AT),
        false,
        SignatureProviderErrorCode.UNAVAILABLE);
  }

  @Test
  void cancelMovesTheDeadlineToNowWithMilliseconds() throws IOException {
    respondWith("document-pending");
    expectCall()
        .andExpect(jsonPath("$.variables.id").value(DOCUMENT_ID))
        .andExpect(
            jsonPath("$.variables.document.deadline_at")
                .value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z")))
        .andRespond(withSuccess(fixture("update-document"), MediaType.APPLICATION_JSON));

    gateway.cancel(DOCUMENT_ID);

    api.verify();
  }

  @ParameterizedTest
  @ValueSource(strings = {"document-signed", "document-not-found"})
  void cancelHasNothingToBlockOnAFinishedOrMissingDocument(String state) throws IOException {
    respondWith(state);

    gateway.cancel(DOCUMENT_ID);

    api.verify();
  }

  @Test
  void cancelAcceptsADocumentDeletedMeanwhile() throws IOException {
    respondWith("document-pending");
    respondWith("update-document-not-found");

    gateway.cancel(DOCUMENT_ID);

    api.verify();
  }

  @ParameterizedTest
  @CsvSource({"SIGNED_PDF, assinado.pdf", "PADES, certificado.pdf"})
  void downloadsEachFileFromItsOwnLink(SignedFileKind kind, String fileName) throws IOException {
    respondWith("files");
    byte[] pdf = "%PDF-signed".getBytes(StandardCharsets.UTF_8);
    files
        .expect(
            requestTo("https://api.autentique.com.br/documentos/" + DOCUMENT_ID + "/" + fileName))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(pdf, MediaType.APPLICATION_PDF));

    assertThat(gateway.download(DOCUMENT_ID, kind)).isEqualTo(pdf);
  }

  @Test
  void aFileThatIsNotThereYetFailsTransientlyWithoutExposingItsLink() throws IOException {
    respondWith("files");
    files
        .expect(method(HttpMethod.GET))
        .andRespond(withException(new SocketTimeoutException("Read timed out")));
    assertThatThrownBy(() -> gateway.download(DOCUMENT_ID, SignedFileKind.PADES))
        .hasStackTraceContaining("Read timed out")
        .satisfies(
            exception ->
                assertThat(NestedExceptionUtils.getRootCause(exception))
                    .isInstanceOf(SocketTimeoutException.class))
        .extracting(exception -> exception.getCause().toString())
        .asString()
        .doesNotContain("assinado.pdf", "certificado.pdf");

    files.reset();
    respondAfterReset("files");
    files.expect(method(HttpMethod.GET)).andRespond(withStatus(HttpStatus.NOT_FOUND));
    assertFailure(() -> gateway.download(DOCUMENT_ID, SignedFileKind.PADES), false);

    files.reset();
    respondAfterReset("files");
    files
        .expect(method(HttpMethod.GET))
        .andRespond(withSuccess(new byte[0], MediaType.APPLICATION_PDF));
    assertFailure(() -> gateway.download(DOCUMENT_ID, SignedFileKind.PADES), false);

    files.reset();
    respondAfterReset("files");
    files.expect(method(HttpMethod.GET)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    assertFailure(() -> gateway.download(DOCUMENT_ID, SignedFileKind.PADES), false);

    api.reset();
    respondWithJson(
        "{\"data\": {\"document\": {\"id\": \"" + DOCUMENT_ID + "\", \"files\": null}}}");
    assertFailure(() -> gateway.download(DOCUMENT_ID, SignedFileKind.PADES), false);

    api.reset();
    respondWithJson(
        "{\"data\": {\"document\": {\"id\": \""
            + DOCUMENT_ID
            + "\", \"files\": {\"certified\": \"https://bad host/secret-certificado.pdf\"}}}}");
    assertThatThrownBy(() -> gateway.download(DOCUMENT_ID, SignedFileKind.PADES))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> {
              assertThat(exception.isPermanent()).isFalse();
              assertThat(exception.getMessage()).doesNotContain("secret-certificado.pdf");
              assertThat(exception.getCause()).isNull();
            });
  }

  @ParameterizedTest
  @CsvSource({
    "401, true, AUTH_FAILED",
    "403, true, AUTH_FAILED",
    "400, true, REJECTED",
    "408, false, UNAVAILABLE",
    "429, false, UNAVAILABLE",
    "500, false, UNAVAILABLE",
    "503, false, UNAVAILABLE"
  })
  void classifiesHttpErrors(
      int status, boolean permanent, SignatureProviderErrorCode expectedCode) {
    expectCall().andRespond(withStatus(HttpStatus.valueOf(status)));

    assertFailure(() -> gateway.find(DOCUMENT_ID), permanent, expectedCode);
  }

  @ParameterizedTest
  @CsvSource({
    "validation, true, REJECTED",
    "Too Many Attempts., false, UNAVAILABLE",
    "Internal server error, false, UNAVAILABLE",
    "Rate limit for Query.document exceeded. Try later., false, UNAVAILABLE"
  })
  void classifiesGraphQlErrors(
      String message, boolean permanent, SignatureProviderErrorCode expectedCode) {
    respondWithJson("{\"errors\": [{\"message\": \"" + message + "\"}], \"data\": null}");

    assertFailure(() -> gateway.find(DOCUMENT_ID), permanent, expectedCode);
  }

  @Test
  void classifiesSignerEmailValidationErrorsAndPreservesTheRejectedFields() throws IOException {
    respondWith("validation-error");

    assertThatThrownBy(() -> gateway.create(request()))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> {
              assertThat(exception.isPermanent()).isTrue();
              assertThat(exception.errorCode())
                  .isEqualTo(SignatureProviderErrorCode.INVALID_SIGNER_EMAIL);
              assertThat(exception.invalidSignerIndexes()).containsExactlyInAnyOrder(0, 1);
              assertThat(exception.getMessage())
                  .contains("validation")
                  .contains("signers.0.email: format_is_invalid")
                  .contains("signers.1.email: format_is_invalid");
            });
  }

  @ParameterizedTest
  @CsvSource({"0", "1"})
  void reportsWhichSignerIndexHadAnInvalidEmail(int index) {
    respondWithJson(
        """
        {
          "errors": [{
            "message": "validation",
            "extensions": {
              "category": "validation",
              "validation": {
                "signers.%d.email": ["format_is_invalid"]
              }
            }
          }],
          "data": null
        }
        """
            .formatted(index));

    assertThatThrownBy(() -> gateway.create(request()))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> {
              assertThat(exception.isPermanent()).isTrue();
              assertThat(exception.errorCode())
                  .isEqualTo(SignatureProviderErrorCode.INVALID_SIGNER_EMAIL);
              assertThat(exception.invalidSignerIndexes()).containsExactly(index);
            });
  }

  @Test
  void preservesNonEmailValidationAndGenericExtensionsDetailsAsRejected() {
    respondWithJson(
        """
        {
          "errors": [{
            "message": "validation",
            "extensions": {
              "category": "validation",
              "validation": {
                "document.name": ["required"]
              }
            }
          }],
          "data": null
        }
        """);

    assertThatThrownBy(() -> gateway.create(request()))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> {
              assertThat(exception.isPermanent()).isTrue();
              assertThat(exception.errorCode()).isEqualTo(SignatureProviderErrorCode.REJECTED);
              assertThat(exception.getMessage()).contains("document.name: required");
            });

    api.reset();
    respondWithJson(
        """
        {
          "errors": [{
            "message": "Plan limit exceeded",
            "extensions": {"reason": "quota_exceeded"}
          }],
          "data": null
        }
        """);

    assertThatThrownBy(() -> gateway.create(request()))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> {
              assertThat(exception.isPermanent()).isTrue();
              assertThat(exception.errorCode()).isEqualTo(SignatureProviderErrorCode.REJECTED);
              assertThat(exception.getMessage())
                  .contains("Plan limit exceeded")
                  .contains("quota_exceeded");
            });
  }

  @Test
  void truncatesVeryLongExtensionsDetailsInErrorMessages() {
    String huge = "x".repeat(800);
    respondWithJson(
        """
        {
          "errors": [{
            "message": "validation",
            "extensions": {"detail": "%s"}
          }],
          "data": null
        }
        """
            .formatted(huge));

    assertThatThrownBy(() -> gateway.create(request()))
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> {
              assertThat(exception.errorCode()).isEqualTo(SignatureProviderErrorCode.REJECTED);
              assertThat(exception.getMessage()).endsWith("...").hasSizeLessThan(600);
            });
  }

  @Test
  void anAnswerThatNeverArrivesOrCannotBeReadFailsTransiently() {
    expectCall().andRespond(withException(new SocketTimeoutException("Read timed out")));
    assertFailure(() -> gateway.create(request()), false);

    api.reset();
    respondWithJson("<html>");
    assertFailure(() -> gateway.find(DOCUMENT_ID), false);
  }

  private AutentiqueSignatureGateway createGateway(
      boolean sandbox, boolean requireCpf, boolean scrollingRequired) {
    return new AutentiqueSignatureGateway(
        apiClient, fileClient, sandbox, requireCpf, scrollingRequired);
  }

  private SignatureRequest request() {
    return new SignatureRequest(
        REFERENCE,
        "Contrato nº " + REFERENCE + " — João e Conceição",
        "Assine o contrato",
        "%PDF-contract".getBytes(StandardCharsets.UTF_8),
        List.of(
            new Signer("client@example.com", "João", "11144477735"),
            new Signer("driver@example.com", "Conceição", "52998224725")),
        DEADLINE);
  }

  private void assertFailure(ThrowingCallable call, boolean permanent) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> assertThat(exception.isPermanent()).isEqualTo(permanent));
  }

  private void assertFailure(
      ThrowingCallable call, boolean permanent, SignatureProviderErrorCode expectedCode) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            SignatureProviderException.class,
            exception -> {
              assertThat(exception.isPermanent()).isEqualTo(permanent);
              assertThat(exception.errorCode()).isEqualTo(expectedCode);
            });
  }

  private ResponseActions expectCall() {
    return api.expect(requestTo(API_URL)).andExpect(method(HttpMethod.POST));
  }

  private void respondWith(String fixture) throws IOException {
    respondWithJson(fixture(fixture));
  }

  private void respondAfterReset(String fixture) throws IOException {
    api.reset();
    respondWith(fixture);
  }

  private void respondWithJson(String json) {
    expectCall().andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
  }

  private AtomicReference<String> captureBodyAndRespond(String fixture) throws IOException {
    AtomicReference<String> body = new AtomicReference<>();
    expectCall()
        .andExpect(
            request ->
                body.set(((MockClientHttpRequest) request).getBodyAsString(StandardCharsets.UTF_8)))
        .andRespond(withSuccess(fixture(fixture), MediaType.APPLICATION_JSON));
    return body;
  }

  private JsonNode readOperations(String multipart) {
    String part = multipart.substring(multipart.indexOf("name=\"operations\""));
    String content = part.substring(part.indexOf("\r\n\r\n") + 4);
    return readJson(content.substring(0, content.indexOf("\r\n--")));
  }

  private JsonNode readJson(String json) {
    return JsonMapper.shared().readTree(json);
  }

  private String documentsPage(boolean hasMorePages, String... documents) {
    return """
    {"data": {"documents": {"has_more_pages": %s, "data": [%s]}}}
    """
        .formatted(hasMorePages, String.join(",", documents));
  }

  private String document(String id, String reference, String createdAt) {
    return """
    {"id": "%s", "name": "Contrato nº %s — A e B", "sandbox": true, "created_at": "%s",
     "deadline_at": null, "signatures": []}
    """
        .formatted(id, reference, createdAt);
  }

  private String fixture(String name) throws IOException {
    return new ClassPathResource("fixtures/autentique/" + name + ".json")
        .getContentAsString(StandardCharsets.UTF_8);
  }
}
