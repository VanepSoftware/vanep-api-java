package br.com.vanep.driverstudent.dto;

import jakarta.validation.constraints.NotBlank;

public record DriverStudentVehicleRequestDTO(
    @NotBlank(message = "{driver_student.vehicle_token.required}") String vehicleToken) {}
