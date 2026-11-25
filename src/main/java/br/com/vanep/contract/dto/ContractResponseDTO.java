package br.com.vanep.contract.dto;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.dto.ContractDocumentResponseDTO;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ContractResponseDTO(
    String token,
    String clientDriverToken,
    String clientToken,
    String clientName,
    String driverToken,
    String driverName,
    String vehicleToken,
    ContractStatus status,
    LocalDate startsOn,
    LocalDate endsOn,
    BigDecimal totalAmount,
    Integer installments,
    BigDecimal installmentAmount,
    BigDecimal lastInstallmentAmount,
    Integer dueDay,
    List<ContractItemResponseDTO> items,
    ContractDocumentResponseDTO document,
    Instant createdAt,
    Instant updatedAt) {}
