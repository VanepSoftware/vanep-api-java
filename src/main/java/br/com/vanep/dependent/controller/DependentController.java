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
  @PreAuthorize("hasAnyRole('ADMIN', 'CLIENT')")
  @ResponseStatus(HttpStatus.CREATED)
  public DependentResponseDTO create(
      Authentication authentication, @Valid @RequestBody DependentCreateDTO dto) {
    return service.create(
        SecurityHelper.requireCallerUid(authentication),
        SecurityHelper.isAdmin(authentication),
        dto);
  }

  @GetMapping
  @PreAuthorize("hasAnyRole('ADMIN', 'CLIENT')")
  public List<DependentResponseDTO> list(Authentication authentication) {
    return service.list(
        SecurityHelper.requireCallerUid(authentication), SecurityHelper.isAdmin(authentication));
  }

  @GetMapping("/{token}")
  @PreAuthorize("@dependentAccess.show(#token, authentication)")
  public DependentResponseDTO getByToken(
      Authentication authentication, @PathVariable String token) {
    return service.getByToken(
        SecurityHelper.requireCallerUid(authentication),
        SecurityHelper.isAdmin(authentication),
        token);
  }

  @PatchMapping("/{token}")
  @PreAuthorize("@dependentAccess.update(#token, authentication)")
  public DependentResponseDTO update(
      Authentication authentication,
      @PathVariable String token,
      @Valid @RequestBody DependentUpdateDTO dto) {
    return service.update(
        SecurityHelper.requireCallerUid(authentication),
        SecurityHelper.isAdmin(authentication),
        token,
        dto);
  }

  @DeleteMapping("/{token}")
  @PreAuthorize("@dependentAccess.delete(#token, authentication)")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(Authentication authentication, @PathVariable String token) {
    service.delete(
        SecurityHelper.requireCallerUid(authentication),
        SecurityHelper.isAdmin(authentication),
        token);
  }

  @GetMapping("/{token}/school-days")
  @PreAuthorize("@dependentAccess.show(#token, authentication)")
  public List<DependentSchoolDayResponseDTO> findSchoolDays(
      Authentication authentication, @PathVariable String token) {
    return service.findSchoolDays(
        SecurityHelper.requireCallerUid(authentication),
        SecurityHelper.isAdmin(authentication),
        token);
  }

  @PutMapping("/{token}/school-days")
  @PreAuthorize("@dependentAccess.update(#token, authentication)")
  public List<DependentSchoolDayResponseDTO> replaceSchoolDays(
      Authentication authentication,
      @PathVariable String token,
      @Valid @RequestBody DependentSchoolDaysRequestDTO request) {
    return service.replaceSchoolDays(
        SecurityHelper.requireCallerUid(authentication),
        SecurityHelper.isAdmin(authentication),
        token,
        request);
  }

  @PostMapping("/{token}/restore")
  @PreAuthorize("@dependentAccess.restore(#token, authentication)")
  public DependentResponseDTO restore(Authentication authentication, @PathVariable String token) {
    return service.restore(
        SecurityHelper.requireCallerUid(authentication),
        SecurityHelper.isAdmin(authentication),
        token);
  }
}
