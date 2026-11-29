package br.com.vanep.clientdriver.controller;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.clientdriver.dto.DriverFamiliesResponseDTO;
import br.com.vanep.clientdriver.service.DriverFamiliesService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/drivers/me/families")
public class DriverFamiliesController {
  private final DriverFamiliesService service;

  public DriverFamiliesController(DriverFamiliesService service) {
    this.service = service;
  }

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  public DriverFamiliesResponseDTO findMyFamilies(Authentication authentication) {
    return service.findMyFamilies(SecurityHelper.requireCallerUid(authentication));
  }
}
