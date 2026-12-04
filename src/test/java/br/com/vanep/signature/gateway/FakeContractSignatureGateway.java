package br.com.vanep.signature.gateway;

import br.com.vanep.signature.enums.SignatureProvider;
import br.com.vanep.signature.enums.SignedFileKind;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.signature.gateway.SignatureEnvelope.SignerLink;
import br.com.vanep.signature.gateway.SignatureEnvelopeState.SignerState;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class FakeContractSignatureGateway implements ContractSignatureGateway {

  private final Map<String, FakeDocument> documents = new LinkedHashMap<>();
  private final List<SignatureRequest> requests = new ArrayList<>();
  private SignatureProviderException failure;

  @Override
  public SignatureEnvelope create(SignatureRequest request) {
    failIfProgrammed();
    requests.add(request);
    String id = "fake-document-" + requests.size();
    documents.put(id, new FakeDocument(id, request));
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
    return document.signUrls.computeIfAbsent(signatureId, id -> "https://sign.example.com/" + id);
  }

  @Override
  public SignatureEnvelopeState find(String providerDocumentId) {
    failIfProgrammed();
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
    if (document == null || !document.isFinished()) {
      throw SignatureProviderException.ofPermanent("No final file for " + providerDocumentId, null);
    }
    return ("%PDF-1.7 " + kind + " " + providerDocumentId).getBytes(StandardCharsets.UTF_8);
  }

  public List<SignatureRequest> createdRequests() {
    return List.copyOf(requests);
  }

  public void sign(String providerDocumentId, String email, Instant signedAt) {
    documents.get(providerDocumentId).signedAt.put(email, signedAt);
  }

  public void reject(String providerDocumentId, String email, Instant rejectedAt) {
    documents.get(providerDocumentId).rejectedAt.put(email, rejectedAt);
  }

  public void delete(String providerDocumentId) {
    documents.remove(providerDocumentId);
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
    private final Map<String, Instant> signedAt = new LinkedHashMap<>();
    private final Map<String, Instant> rejectedAt = new LinkedHashMap<>();
    private final Map<String, String> signUrls = new LinkedHashMap<>();
    private boolean cancelled;

    FakeDocument(String id, SignatureRequest request) {
      this.id = id;
      this.request = request;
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
          true,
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
