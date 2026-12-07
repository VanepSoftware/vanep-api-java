package br.com.vanep.signature.gateway;

import br.com.vanep.signature.enums.SignatureProvider;
import br.com.vanep.signature.enums.SignedFileKind;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.signature.gateway.SignatureEnvelope.SignerLink;
import br.com.vanep.signature.gateway.SignatureEnvelopeState.SignerState;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class FakeContractSignatureGateway implements ContractSignatureGateway {

  private final Map<String, FakeDocument> documents = new LinkedHashMap<>();
  private final Map<String, FakeDocument> deleted = new LinkedHashMap<>();
  private final List<SignatureRequest> requests = new ArrayList<>();
  private final List<String> issuedLinks = new ArrayList<>();
  private SignatureProviderException failure;
  private boolean sandbox = true;
  private boolean answerLost;
  private SignedFileKind missingFile;
  private final List<String> reads = new ArrayList<>();
  private final Set<String> unreadable = new HashSet<>();
  private Runnable duringCreate = () -> {};
  private Runnable duringNextFind = () -> {};
  private Runnable duringNextDownload = () -> {};

  @Override
  public SignatureEnvelope create(SignatureRequest request) {
    failIfProgrammed();
    requests.add(request);
    duringCreate.run();
    String id = "fake-document-" + requests.size();
    documents.put(id, new FakeDocument(id, request, sandbox));
    if (answerLost) {
      answerLost = false;
      throw SignatureProviderException.ofTransient("The answer never arrived", null);
    }
    return documents.get(id).toEnvelope();
  }

  @Override
  public List<SignatureEnvelope> findByReference(String reference, Instant createdSince) {
    failIfProgrammed();
    return documents.values().stream()
        .filter(document -> document.request.reference().equals(reference))
        .map(FakeDocument::toEnvelope)
        .toList();
  }

  @Override
  public String createSignUrl(String providerDocumentId, String signatureId) {
    failIfProgrammed();
    FakeDocument document = documents.get(providerDocumentId);
    if (document == null || !document.hasSignature(signatureId)) {
      throw SignatureProviderException.ofPermanent("No signature " + signatureId, null);
    }
    issuedLinks.add(signatureId);
    return document.signUrls.computeIfAbsent(signatureId, id -> "https://sign.example.com/" + id);
  }

  @Override
  public SignatureEnvelopeState find(String providerDocumentId) {
    failIfProgrammed();
    reads.add(providerDocumentId);
    SignatureEnvelopeState state = readState(providerDocumentId);
    Runnable action = duringNextFind;
    duringNextFind = () -> {};
    action.run();
    return state;
  }

  private SignatureEnvelopeState readState(String providerDocumentId) {
    if (unreadable.contains(providerDocumentId)) {
      throw SignatureProviderException.ofTransient("No answer for " + providerDocumentId, null);
    }
    FakeDocument document = documents.get(providerDocumentId);
    return document == null ? SignatureEnvelopeState.ofDeleted() : document.toState();
  }

  @Override
  public void cancel(String providerDocumentId) {
    failIfProgrammed();
    FakeDocument document = documents.get(providerDocumentId);
    if (document != null) {
      document.cancelled = true;
    }
  }

  @Override
  public byte[] download(String providerDocumentId, SignedFileKind kind) {
    failIfProgrammed();
    FakeDocument document = documents.get(providerDocumentId);
    if (kind == missingFile) {
      throw SignatureProviderException.ofTransient(kind + " is not available yet", null);
    }
    if (document == null || !document.isFinished()) {
      throw SignatureProviderException.ofPermanent("No final file for " + providerDocumentId, null);
    }
    Runnable action = duringNextDownload;
    duringNextDownload = () -> {};
    action.run();
    return ("%PDF-1.7 " + kind + " " + providerDocumentId).getBytes(StandardCharsets.UTF_8);
  }

  public List<SignatureRequest> createdRequests() {
    return List.copyOf(requests);
  }

  public List<String> issuedLinks() {
    return List.copyOf(issuedLinks);
  }

  public void reset() {
    documents.clear();
    deleted.clear();
    requests.clear();
    issuedLinks.clear();
    failure = null;
    sandbox = true;
    answerLost = false;
    missingFile = null;
    reads.clear();
    unreadable.clear();
    duringCreate = () -> {};
    duringNextFind = () -> {};
    duringNextDownload = () -> {};
  }

  public List<String> reads() {
    return List.copyOf(reads);
  }

  public void stopAnsweringFor(String providerDocumentId) {
    unreadable.add(providerDocumentId);
  }

  public void runDuringCreate(Runnable action) {
    duringCreate = action;
  }

  // Answers with the state read before the action, as a slow provider does.
  public void runDuringNextFind(Runnable action) {
    duringNextFind = action;
  }

  public void runDuringNextDownload(Runnable action) {
    duringNextDownload = action;
  }

  public boolean isCancelled(String providerDocumentId) {
    return documents.get(providerDocumentId).cancelled;
  }

  public void withholdFile(SignedFileKind kind) {
    missingFile = kind;
  }

  public void loseNextCreateAnswer() {
    answerLost = true;
  }

  public void createOutsideSandbox() {
    sandbox = false;
  }

  public void sign(String providerDocumentId, String email, Instant signedAt) {
    documents.get(providerDocumentId).signedAt.put(email, signedAt);
  }

  public void reject(String providerDocumentId, String email, Instant rejectedAt) {
    documents.get(providerDocumentId).rejectedAt.put(email, rejectedAt);
  }

  public void delete(String providerDocumentId) {
    deleted.put(providerDocumentId, documents.remove(providerDocumentId));
  }

  public void restore(String providerDocumentId) {
    documents.put(providerDocumentId, deleted.remove(providerDocumentId));
  }

  public void failWith(SignatureProviderException exception) {
    failure = exception;
  }

  public void recover() {
    failure = null;
  }

  private void failIfProgrammed() {
    if (failure != null) {
      throw failure;
    }
  }

  private static class FakeDocument {
    private final String id;
    private final SignatureRequest request;
    private final boolean sandbox;
    private final Map<String, Instant> signedAt = new LinkedHashMap<>();
    private final Map<String, Instant> rejectedAt = new LinkedHashMap<>();
    private final Map<String, String> signUrls = new LinkedHashMap<>();
    private boolean cancelled;

    FakeDocument(String id, SignatureRequest request, boolean sandbox) {
      this.id = id;
      this.request = request;
      this.sandbox = sandbox;
    }

    boolean hasSignature(String signatureId) {
      return request.signersInOrder().stream()
          .anyMatch(signer -> signatureIdOf(signer).equals(signatureId));
    }

    boolean isFinished() {
      return request.signersInOrder().stream()
          .allMatch(signer -> signedAt.containsKey(signer.email()));
    }

    SignatureEnvelope toEnvelope() {
      return new SignatureEnvelope(
          SignatureProvider.AUTENTIQUE,
          id,
          sandbox,
          !cancelled && !isFinished(),
          request.signersInOrder().stream()
              .map(
                  signer ->
                      new SignerLink(
                          signer.email(),
                          signatureIdOf(signer),
                          signUrls.get(signatureIdOf(signer))))
              .toList());
    }

    SignatureEnvelopeState toState() {
      return new SignatureEnvelopeState(
          request.signersInOrder().stream()
              .map(
                  signer ->
                      new SignerState(
                          signatureIdOf(signer),
                          signedAt.get(signer.email()),
                          rejectedAt.get(signer.email())))
              .toList(),
          isFinished(),
          false);
    }

    String signatureIdOf(Signer signer) {
      return id + "-" + signer.email();
    }
  }
}
