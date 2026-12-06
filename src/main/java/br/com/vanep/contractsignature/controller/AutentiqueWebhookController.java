package br.com.vanep.contractsignature.controller;

import br.com.vanep.contractsignature.service.SignatureWebhookService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/webhooks/autentique")
public class AutentiqueWebhookController {

  private final SignatureWebhookService service;

  public AutentiqueWebhookController(SignatureWebhookService service) {
    this.service = service;
  }

  // The signature covers the exact bytes, so the body is not parsed here.
  @PostMapping
  public void receive(
      @RequestBody(required = false) byte[] body,
      @RequestHeader(name = "x-autentique-signature", required = false) String signature) {
    service.receive(body == null ? new byte[0] : body, signature);
  }
}
