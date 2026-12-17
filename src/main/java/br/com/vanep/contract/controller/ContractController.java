package br.com.vanep.contract.controller;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.contract.dto.ContractListItemDTO;
import br.com.vanep.contract.dto.ContractMeCountsResponseDTO;
import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractMeGroup;
import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.repository.ContractAdminFilter;
import br.com.vanep.contract.service.ContractMeService;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractsignature.service.ContractAdminStatusService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/contracts")
public class ContractController {

  // A search is a name or a token prefix: anything longer is not a search.
  static final int SEARCH_MAX_LENGTH = 100;

  private final ContractService service;
  private final ContractMeService meService;
  private final ContractAdminStatusService adminStatus;

  public ContractController(
      ContractService service,
      ContractMeService meService,
      ContractAdminStatusService adminStatus) {
    this.service = service;
    this.meService = meService;
    this.adminStatus = adminStatus;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('list_contracts')")
  public Page<ContractResponseDTO> list(
      @RequestParam(required = false) ContractDocumentStatus documentStatus,
      @RequestParam(name = "situation", required = false) List<ContractSituation> situations,
      @RequestParam(defaultValue = "false") boolean needsAction,
      @RequestParam(name = "q", required = false)
          @Size(max = SEARCH_MAX_LENGTH, message = "{contract.search.too_long}")
          String text,
      @RequestParam(name = "driver", required = false) String driverToken,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant updatedFrom,
      @PageableDefault Pageable pageable,
      Authentication authentication) {
    ContractAdminFilter filter =
        new ContractAdminFilter(
            situations == null ? Set.of() : new HashSet<>(situations),
            needsAction,
            text,
            driverToken,
            updatedFrom,
            documentStatus);
    return service.findAll(
        filter, pageable, SecurityHelper.hasAuthority(authentication, "show_contract"));
  }

  @GetMapping("/me")
  @PreAuthorize("isAuthenticated()")
  public Page<ContractListItemDTO> listMine(
      @RequestParam ContractMeGroup group,
      @RequestParam(name = "q", required = false)
          @Size(max = SEARCH_MAX_LENGTH, message = "{contract.search.too_long}")
          String text,
      @PageableDefault Pageable pageable,
      Authentication authentication) {
    return meService.findPage(
        SecurityHelper.requireCallerUid(authentication), group, text, pageable);
  }

  @GetMapping("/me/counts")
  @PreAuthorize("isAuthenticated()")
  public ContractMeCountsResponseDTO countMine(Authentication authentication) {
    return meService.count(SecurityHelper.requireCallerUid(authentication));
  }

  @GetMapping("/{token}")
  @PreAuthorize("hasAuthority('show_contract') or @sec.isContractParty(#token, authentication)")
  public ContractResponseDTO get(@PathVariable String token, Authentication authentication) {
    return service.findByToken(token, SecurityHelper.hasAuthority(authentication, "show_contract"));
  }

  @PatchMapping("/{token}")
  @PreAuthorize("hasAuthority('update_contract')")
  public ContractResponseDTO update(
      @PathVariable String token,
      @Valid @RequestBody ContractUpdateRequestDTO request,
      Authentication authentication) {
    return adminStatus.update(
        token, request, SecurityHelper.hasAuthority(authentication, "show_contract"));
  }

  @DeleteMapping("/{token}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("hasAuthority('delete_contract')")
  public void delete(@PathVariable String token) {
    adminStatus.delete(token);
  }

  @PostMapping("/{token}/restore")
  @PreAuthorize("hasAuthority('restore_contract')")
  public ContractResponseDTO restore(@PathVariable String token, Authentication authentication) {
    return service.restore(token, SecurityHelper.hasAuthority(authentication, "show_contract"));
  }
}
