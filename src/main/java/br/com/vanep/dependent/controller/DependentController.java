package br.com.vanep.dependent.controller;

import br.com.vanep.contract.dto.DependentContractDTO;
import br.com.vanep.dependent.dto.DependentCreateDTO;
import br.com.vanep.dependent.dto.DependentResponseDTO;
import br.com.vanep.dependent.dto.DependentSchoolDayResponseDTO;
import br.com.vanep.dependent.dto.DependentSchoolDaysRequestDTO;
import br.com.vanep.dependent.dto.DependentUpdateDTO;
import br.com.vanep.dependent.service.DependentService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dependent")
public class DependentController {

  private final DependentService service;

  public DependentController(DependentService service) {
    this.service = service;
  }

  @PostMapping
  @PreAuthorize("hasAuthority('create_dependent')")
  @ResponseStatus(HttpStatus.CREATED)
  public DependentResponseDTO create(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DependentCreateDTO dto) {
    return service.create(jwt, dto);
  }

  @GetMapping
  @PreAuthorize("hasAuthority('list_dependents')")
  public List<DependentResponseDTO> list(@AuthenticationPrincipal Jwt jwt) {
    return service.list(jwt);
  }

  @GetMapping("/shared")
  @PreAuthorize("hasAuthority('list_dependents')")
  public List<DependentResponseDTO> listShared(@AuthenticationPrincipal Jwt jwt) {
    return service.listShared(jwt);
  }

  @GetMapping("/{token}")
  @PreAuthorize("hasAuthority('show_dependent')")
  public DependentResponseDTO getByToken(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
    return service.getByToken(jwt, token);
  }

  @PatchMapping("/{token}")
  @PreAuthorize("hasAuthority('update_dependent')")
  public DependentResponseDTO update(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable String token,
      @Valid @RequestBody DependentUpdateDTO dto) {
    return service.update(jwt, token, dto);
  }

  @DeleteMapping("/{token}")
  @PreAuthorize("hasAuthority('delete_dependent')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
    service.delete(jwt, token);
  }

  @GetMapping("/{token}/contract")
  @PreAuthorize("hasAuthority('show_dependent')")
  public DependentContractDTO findContract(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
    return service.findContract(jwt, token);
  }

  @GetMapping("/{token}/school-days")
  @PreAuthorize("hasAuthority('show_dependent')")
  public List<DependentSchoolDayResponseDTO> findSchoolDays(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
    return service.findSchoolDays(jwt, token);
  }

  @PutMapping("/{token}/school-days")
  @PreAuthorize("hasAuthority('update_dependent')")
  public List<DependentSchoolDayResponseDTO> replaceSchoolDays(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable String token,
      @Valid @RequestBody DependentSchoolDaysRequestDTO request) {
    return service.replaceSchoolDays(jwt, token, request);
  }

  @PostMapping("/{token}/restore")
  @PreAuthorize("hasAuthority('update_dependent')")
  public DependentResponseDTO restore(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
    return service.restore(jwt, token);
  }
}
