package br.com.vanep.featureflag.controller;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.featureflag.dto.FeatureFlagSettingRequestDTO;
import br.com.vanep.featureflag.dto.FeatureFlagSettingResponseDTO;
import br.com.vanep.featureflag.dto.FeatureFlagsResponseDTO;
import br.com.vanep.featureflag.service.FeatureFlagService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/feature-flags")
public class FeatureFlagController {

  private final FeatureFlagService service;

  public FeatureFlagController(FeatureFlagService service) {
    this.service = service;
  }

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  public FeatureFlagsResponseDTO findForCaller() {
    return service.findForCaller();
  }

  @GetMapping("/settings")
  @PreAuthorize("hasAuthority('list_feature_flags')")
  public List<FeatureFlagSettingResponseDTO> listSettings() {
    return service.findSettings();
  }

  @PutMapping("/settings/{name}")
  @PreAuthorize("hasAuthority('update_feature_flag')")
  public FeatureFlagSettingResponseDTO updateSetting(
      @PathVariable String name,
      @RequestBody @Valid FeatureFlagSettingRequestDTO request,
      Authentication authentication) {
    return service.updateSetting(name, request, SecurityHelper.requireCallerUid(authentication));
  }
}
