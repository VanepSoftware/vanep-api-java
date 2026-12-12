package br.com.vanep.contractsignature.controller;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contractsignature.dto.ContractRefusalRequestDTO;
import br.com.vanep.contractsignature.dto.SignatureLinkResponseDTO;
import br.com.vanep.contractsignature.service.ContractRefusalService;
import br.com.vanep.contractsignature.service.ContractSignatureService;
import br.com.vanep.contractsignature.service.SignatureLinkService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/contracts/{token}")
public class ContractSignatureController {

  private final SignatureLinkService links;
  private final ContractSignatureService signatures;
  private final ContractRefusalService refusals;

  public ContractSignatureController(
      SignatureLinkService links,
      ContractSignatureService signatures,
      ContractRefusalService refusals) {
    this.links = links;
    this.signatures = signatures;
    this.refusals = refusals;
  }

  // Only the parties: support never forwards a signing link (S5).
  @GetMapping("/signature-link")
  @PreAuthorize("@sec.isContractParty(#token, authentication)")
  public SignatureLinkResponseDTO findLink(
      @PathVariable String token, Authentication authentication) {
    return links.findLink(token, SecurityHelper.getCallerUid(authentication).orElse(null));
  }

  @PostMapping("/refuse")
  @PreAuthorize("@sec.isContractParty(#token, authentication)")
  public ContractResponseDTO refuse(
      @PathVariable String token,
      @Valid @RequestBody ContractRefusalRequestDTO request,
      Authentication authentication) {
    return refusals.refuse(
        token, SecurityHelper.getCallerUid(authentication).orElse(null), request);
  }

  @PostMapping("/signature/retry")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @PreAuthorize("hasAuthority('update_contract')")
  public void retrySending(@PathVariable String token) {
    signatures.retrySending(token);
  }
}
