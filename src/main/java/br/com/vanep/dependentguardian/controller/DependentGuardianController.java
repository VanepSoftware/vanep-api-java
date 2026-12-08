package br.com.vanep.dependentguardian.controller;

import br.com.vanep.dependentguardian.dto.DependentGuardianPermissionsDTO;
import br.com.vanep.dependentguardian.dto.DependentGuardianResponseDTO;
import br.com.vanep.dependentguardian.dto.GuardianInvitePreviewDTO;
import br.com.vanep.dependentguardian.service.DependentGuardianService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class DependentGuardianController {

  private final DependentGuardianService service;

  public DependentGuardianController(DependentGuardianService service) {
    this.service = service;
  }

  @PostMapping("/dependent/{token}/guardian-invite")
  @PreAuthorize("hasAuthority('update_dependent')")
  @ResponseStatus(HttpStatus.CREATED)
  public DependentGuardianResponseDTO invite(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable String token,
      @Valid @RequestBody DependentGuardianPermissionsDTO permissions) {
    return service.invite(jwt, token, permissions);
  }

  @GetMapping("/dependent/{token}/guardian")
  @PreAuthorize("hasAuthority('show_dependent')")
  public DependentGuardianResponseDTO find(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
    return service.findOfDependent(jwt, token);
  }

  @DeleteMapping("/dependent/{token}/guardian")
  @PreAuthorize("hasAuthority('update_dependent')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
    service.remove(jwt, token);
  }

  @PutMapping("/dependent/{token}/guardian/permissions")
  @PreAuthorize("hasAuthority('update_dependent')")
  public DependentGuardianResponseDTO updatePermissions(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable String token,
      @Valid @RequestBody DependentGuardianPermissionsDTO permissions) {
    return service.updatePermissions(jwt, token, permissions);
  }

  @PostMapping("/dependent/{token}/guardian/approve")
  @PreAuthorize("hasAuthority('update_dependent')")
  public DependentGuardianResponseDTO approve(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
    return service.approve(jwt, token);
  }

  @GetMapping("/guardian-invites/{code}")
  @PreAuthorize("hasAuthority('show_dependent')")
  public GuardianInvitePreviewDTO preview(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String code) {
    return service.preview(jwt, code);
  }

  @PostMapping("/guardian-invites/{code}/accept")
  @PreAuthorize("hasAuthority('show_dependent')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void accept(@AuthenticationPrincipal Jwt jwt, @PathVariable String code) {
    service.accept(jwt, code);
  }

  @DeleteMapping("/clients/me/shared-dependents/{token}")
  @PreAuthorize("hasAuthority('show_dependent')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void leave(@AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
    service.leave(jwt, token);
  }
}
