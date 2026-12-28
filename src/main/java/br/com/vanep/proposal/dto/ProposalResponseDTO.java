package br.com.vanep.proposal.dto;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.enums.ProposalDeclineReason;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.schedule.dto.ScheduleSlotResponseDTO;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

// vehicle is null for the client, who sees it in the signed contract. pendingCredentials is null
// for
// the client, who only learns through awaitingCredentials that the accept waits for the driver's
// credentials.
public record ProposalResponseDTO(
    String token,
    String serviceRequestToken,
    String clientDriverToken,
    @Nullable Integer driverWaitToleranceMinutes,
    Integer version,
    ProposalStatus status,
    Instant validUntil,
    LocalDate startsOn,
    LocalDate endsOn,
    BigDecimal totalAmount,
    Integer installments,
    BigDecimal installmentAmount,
    BigDecimal lastInstallmentAmount,
    Integer dueDay,
    BigDecimal enrollmentFee,
    AdjustmentPolicy adjustmentPolicy,
    CancellationPolicy cancellationPolicy,
    @Nullable Vehicle vehicle,
    @Nullable String message,
    @Nullable ProposalDeclineReason declineReason,
    @Nullable String declineNote,
    Instant acceptedAt,
    @Nullable String contractToken,
    boolean awaitingCredentials,
    @Nullable List<PendingCredentialResponseDTO> pendingCredentials,
    List<Item> items,
    List<Adjustment> adjustments,
    Instant createdAt,
    Instant updatedAt) {

  // dependentName and pickupAddress are null for the driver (LGPD); dependentAge is null for the
  // client.
  public record Item(
      @Nullable String dependentToken,
      @Nullable String dependentName,
      @Nullable String dependentFirstName,
      @Nullable Integer dependentAge,
      @Nullable String schoolName,
      @Nullable AddressResponseDTO schoolAddress,
      @Nullable String pickupNeighborhood,
      @Nullable String pickupCityName,
      @Nullable String pickupStateUf,
      @Nullable AddressResponseDTO pickupAddress,
      List<ScheduleSlotResponseDTO> slots) {}

  public record Vehicle(
      @Nullable String token,
      @Nullable String plate,
      @Nullable String brand,
      @Nullable String model,
      @Nullable Integer manufactureYear,
      @Nullable String color,
      Integer capacity) {}

  public record Adjustment(
      ProposalAdjustmentField field,
      @Nullable String suggestedValue,
      @Nullable String note,
      Instant createdAt,
      @Nullable Instant answeredAt) {}
}
