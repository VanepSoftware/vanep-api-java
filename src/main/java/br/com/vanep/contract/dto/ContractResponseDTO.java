package br.com.vanep.contract.dto;

import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.dto.ContractDocumentResponseDTO;
import br.com.vanep.contractdocument.dto.ContractSignatureResponseDTO;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

// ContractViewer decides who gets clientPhone, vehicleToken and vehicle.
public record ContractResponseDTO(
    String token,
    String clientDriverToken,
    String clientToken,
    String clientName,
    @Nullable String clientPhone,
    String driverToken,
    String driverName,
    String driverDisplayName,
    @Nullable Integer driverWaitToleranceMinutes,
    @Nullable String vehicleToken,
    @Nullable ContractVehicleResponseDTO vehicle,
    ContractStatus status,
    ContractSituation situation,
    LocalDate startsOn,
    LocalDate endsOn,
    BigDecimal totalAmount,
    Integer installments,
    BigDecimal installmentAmount,
    BigDecimal lastInstallmentAmount,
    Integer dueDay,
    List<ContractItemResponseDTO> items,
    @Nullable ContractDocumentResponseDTO document,
    @Nullable ContractSignatureResponseDTO signature,
    @Nullable Instant closedAt,
    Instant createdAt,
    Instant updatedAt) {}
