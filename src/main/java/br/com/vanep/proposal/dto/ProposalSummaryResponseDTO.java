package br.com.vanep.proposal.dto;

import br.com.vanep.proposal.enums.ProposalStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

// pendingCredentials is null for the client, as in ProposalResponseDTO.
public record ProposalSummaryResponseDTO(
    String token,
    Integer version,
    ProposalStatus status,
    BigDecimal totalAmount,
    Integer installments,
    BigDecimal installmentAmount,
    BigDecimal lastInstallmentAmount,
    Instant validUntil,
    LocalDate startsOn,
    List<ProposalResponseDTO.Adjustment> pendingAdjustments,
    boolean awaitingCredentials,
    @Nullable List<PendingCredentialResponseDTO> pendingCredentials,
    @Nullable Instant keptAt,
    @Nullable ProposalContractResponseDTO contract) {}
