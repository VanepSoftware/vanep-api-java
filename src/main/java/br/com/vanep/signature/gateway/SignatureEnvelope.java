package br.com.vanep.signature.gateway;

import br.com.vanep.signature.enums.SignatureProvider;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record SignatureEnvelope(
    SignatureProvider provider,
    String providerDocumentId,
    boolean sandbox,
    boolean signable,
    List<SignerLink> signersInOrder) {

  // signUrl is null while the provider has not issued a link for a signer it reaches by e-mail.
  public record SignerLink(String email, String signatureId, @Nullable String signUrl) {}
}
