package br.com.vanep.dependent.controller;

import br.com.vanep.auth.security.SecurityHelper;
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
import org.springframework.security.core.Authentication;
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
      Authentication authentication, @Valid @RequestBody DependentCreateDTO dto) {
    return service.create(
        SecurityHelper.requireCallerUid(authentication), isAdmin(authentication), dto);
  }

  @GetMapping
  @PreAuthorize("hasAuthority('list_dependents')")
  public List<DependentResponseDTO> list(Authentication authentication) {
    return service.list(SecurityHelper.requireCallerUid(authentication), isAdmin(authentication));
  }

  @GetMapping("/{token}")
  @PreAuthorize("hasAuthority('show_dependent')")
  public DependentResponseDTO getByToken(
      Authentication authentication, @PathVariable String token) {
    return service.getByToken(
        SecurityHelper.requireCallerUid(authentication), isAdmin(authentication), token);
  }

  @PatchMapping("/{token}")
  @PreAuthorize("hasAuthority('update_dependent')")
  public DependentResponseDTO update(
      Authentication authentication,
      @PathVariable String token,
      @Valid @RequestBody DependentUpdateDTO dto) {
    return service.update(
        SecurityHelper.requireCallerUid(authentication), isAdmin(authentication), token, dto);
  }

  @DeleteMapping("/{token}")
  @PreAuthorize("hasAuthority('delete_dependent')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(Authentication authentication, @PathVariable String token) {
    service.delete(SecurityHelper.requireCallerUid(authentication), isAdmin(authentication), token);
  }

  @GetMapping("/{token}/school-days")
  @PreAuthorize("hasAuthority('show_dependent')")
  public List<DependentSchoolDayResponseDTO> findSchoolDays(
      Authentication authentication, @PathVariable String token) {
    return service.findSchoolDays(
        SecurityHelper.requireCallerUid(authentication), isAdmin(authentication), token);
  }

  @PutMapping("/{token}/school-days")
  @PreAuthorize("hasAuthority('update_dependent')")
  public List<DependentSchoolDayResponseDTO> replaceSchoolDays(
      Authentication authentication,
      @PathVariable String token,
      @Valid @RequestBody DependentSchoolDaysRequestDTO request) {
    return service.replaceSchoolDays(
        SecurityHelper.requireCallerUid(authentication), isAdmin(authentication), token, request);
  }

  @PostMapping("/{token}/restore")
  @PreAuthorize("hasAuthority('update_dependent')")
  public DependentResponseDTO restore(Authentication authentication, @PathVariable String token) {
    return service.restore(
        SecurityHelper.requireCallerUid(authentication), isAdmin(authentication), token);
  }

  private static boolean isAdmin(Authentication authentication) {
    return SecurityHelper.hasAuthority(authentication, "ROLE_ADMIN");
  }
}
