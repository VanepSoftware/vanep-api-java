package br.com.vanep.signature.gateway;

import br.com.vanep.signature.enums.SignatureProvider;

public record SignatureWebhookEvent(
    SignatureProvider provider,
    String id,
    String type,
    String providerDocumentId,
    boolean deliveryFailed) {}
