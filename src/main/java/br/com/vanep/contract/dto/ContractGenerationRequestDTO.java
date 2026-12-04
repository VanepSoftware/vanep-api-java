package br.com.vanep.contract.dto;

import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schooltransportcredential.dto.CredentialDTO;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

// Internal: what an accepted proposal hands to the contract, so the contract never reads the
// proposal. It is built by the code, never from a request body.
public record ContractGenerationRequestDTO(
    String clientDriverToken,
    LocalDate startsOn,
    LocalDate endsOn,
    BigDecimal totalAmount,
    Integer installments,
    Integer dueDay,
    BigDecimal enrollmentFee,
    AdjustmentPolicy adjustmentPolicy,
    CancellationPolicy cancellationPolicy,
    Long vehicleId,
    Vehicle vehicle,
    List<Item> items,
    List<CredentialDTO> credentials,
    Proposal proposal,
    Instant childDataConsentAt) {

  public record Vehicle(
      String plate,
      String brand,
      String model,
      Integer manufactureYear,
      String color,
      Integer capacity) {}

  public record Item(Long dependentId, List<ScheduleSlotRequestDTO> slots) {}

  public record Proposal(String token, Integer version, Instant acceptedAt) {}
}
