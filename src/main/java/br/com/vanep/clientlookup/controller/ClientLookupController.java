package br.com.vanep.clientlookup.controller;

import br.com.vanep.clientlookup.dto.ClientSearchRequestDTO;
import br.com.vanep.clientlookup.dto.ClientSummaryResponseDTO;
import br.com.vanep.clientlookup.service.ClientLookupService;
import jakarta.validation.Valid;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clients")
public class ClientLookupController {

  private final ClientLookupService service;

  public ClientLookupController(ClientLookupService service) {
    this.service = service;
  }

  @PostMapping("/search")
  @PreAuthorize("hasRole('ADMIN')")
  public PagedModel<ClientSummaryResponseDTO> search(
      @Valid @RequestBody ClientSearchRequestDTO request) {
    return service.search(request);
  }
}
