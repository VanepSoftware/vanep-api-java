package br.com.vanep.signature.gateway;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record SignatureEnvelopeState(
    List<SignerState> signersInOrder, boolean finished, boolean deleted) {

  // A document the provider says does not exist is an answer, never a SignatureProviderException.
  public static SignatureEnvelopeState ofDeleted() {
    return new SignatureEnvelopeState(List.of(), false, true);
  }

  public record SignerState(
      String signatureId, @Nullable Instant signedAt, @Nullable Instant rejectedAt) {}
}
