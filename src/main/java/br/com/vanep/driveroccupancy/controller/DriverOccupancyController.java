package br.com.vanep.driveroccupancy.controller;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.driveroccupancy.dto.DriverOccupancyResponseDTO;
import br.com.vanep.driveroccupancy.service.DriverOccupancyService;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/drivers/me/occupancy")
public class DriverOccupancyController {
  private final DriverOccupancyService service;

  public DriverOccupancyController(DriverOccupancyService service) {
    this.service = service;
  }

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  public DriverOccupancyResponseDTO findMyOccupancy(
      Authentication authentication,
      @RequestParam(required = false) String vehicleToken,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate date) {
    return service.findMyOccupancy(
        SecurityHelper.requireCallerUid(authentication), vehicleToken, date);
  }
}
