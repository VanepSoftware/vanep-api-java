package br.com.vanep.signature.gateway;

import br.com.vanep.signature.dto.AutentiqueResponseDTO;
import br.com.vanep.signature.dto.AutentiqueResponseDTO.Data;
import br.com.vanep.signature.dto.AutentiqueResponseDTO.Document;
import br.com.vanep.signature.dto.AutentiqueResponseDTO.DocumentPage;
import br.com.vanep.signature.dto.AutentiqueResponseDTO.Event;
import br.com.vanep.signature.dto.AutentiqueResponseDTO.Files;
import br.com.vanep.signature.dto.AutentiqueResponseDTO.Link;
import br.com.vanep.signature.dto.AutentiqueResponseDTO.Signature;
import br.com.vanep.signature.enums.SignatureProvider;
import br.com.vanep.signature.enums.SignedFileKind;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.signature.gateway.SignatureEnvelope.SignerLink;
import br.com.vanep.signature.gateway.SignatureEnvelopeState.SignerState;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class AutentiqueSignatureGateway implements ContractSignatureGateway {

  private static final int PAGE_SIZE = 60;
  private static final Duration CREATION_SLACK = Duration.ofHours(1);

  // Autentique refuses a deadline without milliseconds.
  private static final DateTimeFormatter DEADLINE_FORMAT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private static final String DOCUMENT_FIELDS =
      """
      {
        id name sandbox created_at deadline_at
        signatures {
          public_id email action { name } link { short_link }
          signed { created_at } rejected { created_at }
        }
      }
      """;

  private static final String CREATE_DOCUMENT =
      """
      mutation ($sandbox: Boolean, $document: DocumentInput!, $signers: [SignerInput!]!, $file: Upload!) {
        createDocument(sandbox: $sandbox, document: $document, signers: $signers, file: $file)
      """
          + DOCUMENT_FIELDS
          + "}";

  private static final String CREATE_LINK =
      "mutation ($id: UUID!) { createLinkToSignature(public_id: $id) { short_link } }";

  private static final String FIND_DOCUMENTS =
      """
      query ($limit: Int!, $page: Int!, $showSandbox: Boolean) {
        documents(
          limit: $limit, page: $page, showSandbox: $showSandbox,
          orderBy: { field: "created_at", direction: DESC }
        ) { has_more_pages data
      """
          + DOCUMENT_FIELDS
          + "} }";

  private static final String FIND_DOCUMENT =
      "query ($id: UUID!) { document(id: $id) " + DOCUMENT_FIELDS + "}";

  private static final String FIND_FILES =
      "query ($id: UUID!) { document(id: $id) { files { signed certified } } }";

  private static final String UPDATE_DOCUMENT =
      """
      mutation ($id: UUID!, $document: UpdateDocumentInput!) {
        updateDocument(id: $id, document: $document) { id }
      }
      """;

  private final RestClient api;
  private final RestClient files;
  private final boolean sandbox;
  private final boolean requireCpf;
  private final boolean scrollingRequired;

  public AutentiqueSignatureGateway(
      RestClient autentiqueRestClient,
      RestClient autentiqueFileRestClient,
      @Value("${vanep.signature.autentique.sandbox}") boolean sandbox,
      @Value("${vanep.signature.autentique.require-cpf}") boolean requireCpf,
      @Value("${vanep.signature.autentique.scrolling-required}") boolean scrollingRequired) {
    this.api = autentiqueRestClient;
    this.files = autentiqueFileRestClient;
    this.sandbox = sandbox;
    this.requireCpf = requireCpf;
    this.scrollingRequired = scrollingRequired;
  }

  @Override
  public SignatureEnvelope create(SignatureRequest request) {
    if (!isNamedAfter(request.documentName(), request.reference())) {
      throw SignatureProviderException.ofPermanent(
          "The document name must carry the reference", null);
    }
    Map<String, Object> variables = new HashMap<>();
    variables.put("sandbox", sandbox);
    variables.put("document", buildDocument(request));
    variables.put("signers", request.signersInOrder().stream().map(this::buildSigner).toList());
    variables.put("file", null);

    MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
    parts.add("operations", buildJsonPart(buildOperation(CREATE_DOCUMENT, variables)));
    parts.add("map", buildJsonPart(Map.of("0", List.of("variables.file"))));
    parts.add("0", buildPdfPart(request.pdf()));
    return toEnvelope(
        requireData(post(MediaType.MULTIPART_FORM_DATA, parts), Data::createDocument));
  }

  @Override
  public List<SignatureEnvelope> findByReference(String reference, Instant createdSince) {
    Instant oldest = createdSince.minus(CREATION_SLACK);
    // By id: a document created while the pages are read pushes others to the next page.
    Map<String, Document> matches = new LinkedHashMap<>();
    DocumentPage page;
    int number = 1;
    do {
      page = findPage(number++);
      for (Document document : page.data()) {
        if (isNamedAfter(document.name(), reference)) {
          matches.put(document.id(), document);
        }
      }
    } while (page.hasMorePages() && !requireLastCreatedAt(page).isBefore(oldest));
    return matches.values().stream().map(this::toEnvelope).toList();
  }

  Instant requireLastCreatedAt(DocumentPage page) {
    Instant createdAt = page.data().getLast().createdAt();
    if (createdAt == null) {
      throw SignatureProviderException.ofTransient("Incomplete document list", null);
    }
    return createdAt;
  }

  // Autentique identifies signatures globally by public_id, so providerDocumentId is unused here.
  @Override
  public String createSignUrl(String providerDocumentId, String signatureId) {
    Link link =
        requireData(execute(CREATE_LINK, Map.of("id", signatureId)), Data::createLinkToSignature);
    return link.shortLink();
  }

  @Override
  public SignatureEnvelopeState find(String providerDocumentId) {
    AutentiqueResponseDTO response = execute(FIND_DOCUMENT, Map.of("id", providerDocumentId));
    return response.isDocumentNotFound()
        ? SignatureEnvelopeState.ofDeleted()
        : toState(requireData(response, Data::document));
  }

  // Deleting the document would not stop its signing links; a deadline in the past does.
  @Override
  public void cancel(String providerDocumentId) {
    SignatureEnvelopeState state = find(providerDocumentId);
    if (state.deleted() || state.finished()) {
      return;
    }
    Map<String, Object> document = Map.of("deadline_at", DEADLINE_FORMAT.format(Instant.now()));
    AutentiqueResponseDTO response =
        execute(UPDATE_DOCUMENT, Map.of("id", providerDocumentId, "document", document));
    if (!response.isDocumentNotFound()) {
      requireData(response, Data::updateDocument);
    }
  }

  @Override
  public byte[] download(String providerDocumentId, SignedFileKind kind) {
    Document document =
        requireData(execute(FIND_FILES, Map.of("id", providerDocumentId)), Data::document);
    String url = findFileUrl(document.files(), kind);
    if (url == null) {
      throw SignatureProviderException.ofTransient(kind + " is not available yet", null);
    }
    return downloadFile(url, kind);
  }

  DocumentPage findPage(int number) {
    AutentiqueResponseDTO response =
        execute(FIND_DOCUMENTS, Map.of("limit", PAGE_SIZE, "page", number, "showSandbox", sandbox));
    if (response.hasErrors()) {
      throw SignatureProviderException.ofTransient(
          "Incomplete document list: " + response.describeErrors(), null);
    }
    DocumentPage page = response.data() == null ? null : response.data().documents();
    if (page == null
        || page.data() == null
        || page.hasMorePages() == null
        || (page.hasMorePages() && page.data().isEmpty())) {
      throw SignatureProviderException.ofTransient("Incomplete document list", null);
    }
    return page;
  }

  boolean isNamedAfter(@Nullable String documentName, @Nullable String reference) {
    if (documentName == null || reference == null || reference.isBlank()) {
      return false;
    }
    return Pattern.compile("(?<![\\p{Alnum}_-])" + Pattern.quote(reference) + "(?![\\p{Alnum}_-])")
        .matcher(documentName)
        .find();
  }

  Map<String, Object> buildDocument(SignatureRequest request) {
    Map<String, Object> document = new HashMap<>();
    document.put("name", request.documentName());
    document.put("message", request.message());
    document.put("sortable", true);
    document.put("refusable", false);
    document.put("qualified", false);
    document.put("deadline_at", DEADLINE_FORMAT.format(request.deadlineAt()));
    if (scrollingRequired) {
      document.put("scrolling_required", true);
    }
    return document;
  }

  Map<String, Object> buildSigner(Signer signer) {
    Map<String, Object> input = new HashMap<>();
    input.put("email", signer.email());
    input.put("action", "SIGN");
    if (requireCpf) {
      if (signer.cpf() == null || signer.cpf().isBlank()) {
        throw SignatureProviderException.ofPermanent("Signer CPF is required", null);
      }
      input.put("configs", Map.of("cpf", signer.cpf()));
    }
    return input;
  }

  Map<String, Object> buildOperation(String query, Map<String, Object> variables) {
    return Map.of("query", query, "variables", variables);
  }

  HttpEntity<Object> buildJsonPart(Object content) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    return new HttpEntity<>(content, headers);
  }

  HttpEntity<Object> buildPdfPart(byte[] pdf) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_PDF);
    // Without a file name the part would be sent as a plain field, not as an upload.
    ByteArrayResource file =
        new ByteArrayResource(pdf) {
          @Override
          public String getFilename() {
            return "contract.pdf";
          }
        };
    return new HttpEntity<>(file, headers);
  }

  SignatureEnvelope toEnvelope(Document document) {
    if (document.sandbox() == null) {
      throw SignatureProviderException.ofTransient("Autentique gave an incomplete answer", null);
    }
    boolean expired =
        document.deadlineAt() != null && !document.deadlineAt().isAfter(Instant.now());
    return new SignatureEnvelope(
        SignatureProvider.AUTENTIQUE,
        document.id(),
        document.sandbox(),
        !expired && !document.isRejected() && !document.isSignedByEveryone(),
        document.findSigners().stream().map(this::toSignerLink).toList());
  }

  SignerLink toSignerLink(Signature signature) {
    return new SignerLink(
        signature.email(),
        signature.publicId(),
        signature.link() == null ? null : signature.link().shortLink());
  }

  SignatureEnvelopeState toState(Document document) {
    return new SignatureEnvelopeState(
        document.findSigners().stream()
            .map(
                signer ->
                    new SignerState(
                        signer.publicId(), findTime(signer.signed()), findTime(signer.rejected())))
            .toList(),
        document.isSignedByEveryone(),
        false);
  }

  @Nullable Instant findTime(@Nullable Event event) {
    return event == null ? null : event.createdAt();
  }

  @Nullable String findFileUrl(@Nullable Files available, SignedFileKind kind) {
    if (available == null) {
      return null;
    }
    return switch (kind) {
      case SIGNED_PDF -> available.signed();
      case PADES -> available.certified();
    };
  }

  // The link opens the signed contract by itself, so it never goes into an exception message.
  byte[] downloadFile(String url, SignedFileKind kind) {
    URI target = parseDownloadUri(url, kind);
    try {
      byte[] file =
          files
              .get()
              .uri(target)
              .retrieve()
              .onStatus(
                  HttpStatusCode::isError,
                  (_, response) -> {
                    throw SignatureProviderException.ofTransient(
                        kind + " download answered " + response.getStatusCode(), null);
                  })
              .body(byte[].class);
      if (file == null || file.length == 0) {
        throw SignatureProviderException.ofTransient(kind + " came empty", null);
      }
      return file;
    } catch (RestClientException ex) {
      throw SignatureProviderException.ofTransient(kind + " download failed", ex.getCause());
    }
  }

  URI parseDownloadUri(String url, SignedFileKind kind) {
    try {
      URI uri = URI.create(url);
      String scheme = uri.getScheme();
      boolean supportedScheme = "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme);
      if (!supportedScheme || uri.getHost() == null || uri.getHost().isBlank()) {
        throw SignatureProviderException.ofTransient(kind + " download URL is invalid", null);
      }
      return uri;
    } catch (IllegalArgumentException invalid) {
      throw SignatureProviderException.ofTransient(kind + " download URL is invalid", null);
    }
  }

  AutentiqueResponseDTO execute(String query, Map<String, Object> variables) {
    return post(MediaType.APPLICATION_JSON, buildOperation(query, variables));
  }

  AutentiqueResponseDTO post(MediaType contentType, Object body) {
    try {
      AutentiqueResponseDTO response =
          api.post()
              .contentType(contentType)
              .body(body)
              .retrieve()
              .onStatus(
                  HttpStatusCode::isError,
                  (_, error) -> {
                    throw classifyStatus(error.getStatusCode());
                  })
              .body(AutentiqueResponseDTO.class);
      if (response == null) {
        throw SignatureProviderException.ofTransient("Autentique answered nothing", null);
      }
      return response;
    } catch (RestClientException ex) {
      throw SignatureProviderException.ofTransient("Autentique gave no readable answer", ex);
    }
  }

  SignatureProviderException classifyStatus(HttpStatusCode status) {
    String message = "Autentique answered " + status;
    if (status.is5xxServerError()
        || status.isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS)
        || status.isSameCodeAs(HttpStatus.REQUEST_TIMEOUT)) {
      return SignatureProviderException.ofTransient(message, null);
    }
    if (status.isSameCodeAs(HttpStatus.UNAUTHORIZED) || status.isSameCodeAs(HttpStatus.FORBIDDEN)) {
      return SignatureProviderException.ofAuthFailure(message, null);
    }
    return SignatureProviderException.ofPermanent(message, null);
  }

  SignatureProviderException classifyErrors(AutentiqueResponseDTO response) {
    String message = "Autentique refused the request: " + response.describeErrors();
    if (response.errors().stream().anyMatch(error -> isTemporary(error.message()))) {
      return SignatureProviderException.ofTransient(message, null);
    }
    Set<Integer> invalidSignerIndexes = response.findInvalidSignerIndexes();
    if (!invalidSignerIndexes.isEmpty()) {
      return SignatureProviderException.ofInvalidSignerEmail(message, invalidSignerIndexes, null);
    }
    return SignatureProviderException.ofPermanent(message, null);
  }

  // Autentique also reports its own internal failures this way, with HTTP 200.
  boolean isTemporary(String error) {
    String normalized = String.valueOf(error).toLowerCase(Locale.ROOT);
    return normalized.contains("rate limit")
        || normalized.contains("too many")
        || normalized.contains("internal server error");
  }

  <T> T requireData(AutentiqueResponseDTO response, Function<Data, T> field) {
    if (response.hasErrors()) {
      throw classifyErrors(response);
    }
    T value = response.data() == null ? null : field.apply(response.data());
    if (value == null) {
      throw SignatureProviderException.ofTransient("Autentique gave an incomplete answer", null);
    }
    return value;
  }
}
