package br.com.vanep.signature.gateway;

import java.time.Instant;
import java.util.List;

public record SignatureRequest(
    String reference,
    String documentName,
    String message,
    byte[] pdf,
    List<Signer> signersInOrder,
    Instant deadlineAt) {}
