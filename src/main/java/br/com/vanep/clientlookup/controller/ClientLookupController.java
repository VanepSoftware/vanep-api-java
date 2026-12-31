package br.com.vanep.clientlookup.controller;

import br.com.vanep.clientlookup.dto.ClientDetailsResponseDTO;
import br.com.vanep.clientlookup.dto.ClientSearchRequestDTO;
import br.com.vanep.clientlookup.dto.ClientSummaryResponseDTO;
import br.com.vanep.clientlookup.service.ClientDetailsService;
import br.com.vanep.clientlookup.service.ClientLookupService;
import jakarta.validation.Valid;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clients")
public class ClientLookupController {

  private final ClientLookupService service;
  private final ClientDetailsService detailsService;

  public ClientLookupController(ClientLookupService service, ClientDetailsService detailsService) {
    this.service = service;
    this.detailsService = detailsService;
  }

  @PostMapping("/search")
  @PreAuthorize("hasRole('ADMIN')")
  public PagedModel<ClientSummaryResponseDTO> search(
      @Valid @RequestBody ClientSearchRequestDTO request) {
    return service.search(request);
  }

  @GetMapping("/{token}/details")
  @PreAuthorize("hasRole('ADMIN')")
  public ClientDetailsResponseDTO findDetails(@PathVariable String token) {
    return detailsService.findDetails(token);
  }
}
