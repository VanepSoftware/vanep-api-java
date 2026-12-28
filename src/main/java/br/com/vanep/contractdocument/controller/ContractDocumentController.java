package br.com.vanep.contractdocument.controller;

import br.com.vanep.contract.controller.ContractViewerResolver;
import br.com.vanep.contractdocument.dto.ContractDocumentResponseDTO;
import br.com.vanep.contractdocument.dto.ContractPdfDTO;
import br.com.vanep.contractdocument.dto.ContractSummaryResponseDTO;
import br.com.vanep.contractdocument.service.ContractDocumentService;
import br.com.vanep.media.web.MediaResponder;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/contracts/{token}")
public class ContractDocumentController {

  private final ContractDocumentService service;
  private final MediaResponder mediaResponder;

  public ContractDocumentController(
      ContractDocumentService service, MediaResponder mediaResponder) {
    this.service = service;
    this.mediaResponder = mediaResponder;
  }

  @GetMapping("/document")
  @PreAuthorize("hasAuthority('show_contract') or @sec.isContractParty(#token, authentication)")
  public ResponseEntity<InputStreamResource> downloadDocument(
      @PathVariable String token, @RequestParam(name = "v", required = false) String version) {
    ContractPdfDTO pdf = service.findPdf(token);
    return mediaResponder.respond(pdf.file(), version, pdf.fileName());
  }

  @GetMapping("/document/signed")
  @PreAuthorize("hasAuthority('show_contract') or @sec.isContractParty(#token, authentication)")
  public ResponseEntity<InputStreamResource> downloadSignedDocument(
      @PathVariable String token, @RequestParam(name = "v", required = false) String version) {
    ContractPdfDTO pdf = service.findSignedPdf(token);
    return mediaResponder.respond(pdf.file(), version, pdf.fileName());
  }

  @GetMapping("/summary")
  @PreAuthorize("hasAuthority('show_contract') or @sec.isContractParty(#token, authentication)")
  public ContractSummaryResponseDTO summary(
      @PathVariable String token, Authentication authentication) {
    return service.findSummary(token, ContractViewerResolver.resolve(authentication));
  }

  @PostMapping("/document/retry")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @PreAuthorize("hasAuthority('update_contract')")
  public ContractDocumentResponseDTO retry(@PathVariable String token) {
    return service.retry(token);
  }
}
