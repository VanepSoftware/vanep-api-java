package br.com.vanep.driverstudent.controller;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.driverstudent.dto.DriverStudentResponseDTO;
import br.com.vanep.driverstudent.dto.DriverStudentVehicleRequestDTO;
import br.com.vanep.driverstudent.service.DriverStudentService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/drivers/me/students")
public class DriverStudentController {

  private final DriverStudentService service;

  public DriverStudentController(DriverStudentService service) {
    this.service = service;
  }

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  public List<DriverStudentResponseDTO> findMyStudents(
      Authentication authentication, @RequestParam(required = false) String vehicleToken) {
    return service.findMyStudents(SecurityHelper.requireCallerUid(authentication), vehicleToken);
  }

  @PutMapping("/{token}/vehicle")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("isAuthenticated()")
  public void assignVehicle(
      Authentication authentication,
      @PathVariable String token,
      @Valid @RequestBody DriverStudentVehicleRequestDTO request) {
    service.assignVehicle(
        SecurityHelper.requireCallerUid(authentication), token, request.vehicleToken());
  }
}
