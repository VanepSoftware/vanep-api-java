package br.com.vanep.signature.gateway;

import br.com.vanep.signature.enums.SignedFileKind;
import java.time.Instant;
import java.util.List;

public interface ContractSignatureGateway {

  SignatureEnvelope create(SignatureRequest request);

  List<SignatureEnvelope> findByReference(String reference, Instant createdSince);

  String createSignUrl(String providerDocumentId, String signatureId);

  SignatureEnvelopeState find(String providerDocumentId);

  void cancel(String providerDocumentId);

  byte[] download(String providerDocumentId, SignedFileKind kind);
}
