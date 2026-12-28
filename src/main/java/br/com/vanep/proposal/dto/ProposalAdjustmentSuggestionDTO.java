package br.com.vanep.proposal.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

// The request and the response share this shape: only the attributes of the adjustment's field are
// present. Eight digits are the most whose twelve installments still fit a proposal's total.
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProposalAdjustmentSuggestionDTO(
    @DecimalMin(value = "0", inclusive = false, message = "{contract.amount.invalid}")
        @Digits(integer = 8, fraction = 2, message = "{proposal.adjustment.amount.invalid}")
        @Nullable BigDecimal installmentAmount,
    @Min(value = 1, message = "{contract.installments.invalid}")
        @Max(value = 12, message = "{contract.installments.invalid}")
        @Nullable Integer installments,
    @FutureOrPresent(message = "{proposal.starts_on.past}") @Nullable LocalDate startsOn,
    @Nullable LocalDate endsOn,
    @Size(min = 1, message = "{proposal.adjustment.students.required}")
        @Nullable List<@NotNull(message = "{proposal.item.required}") @Valid ProposalItemRequestDTO>
            students) {

  public static ProposalAdjustmentSuggestionDTO ofPrice(@Nullable BigDecimal installmentAmount) {
    return new ProposalAdjustmentSuggestionDTO(installmentAmount, null, null, null, null);
  }

  public static ProposalAdjustmentSuggestionDTO ofInstallments(@Nullable Integer installments) {
    return new ProposalAdjustmentSuggestionDTO(null, installments, null, null, null);
  }

  public static ProposalAdjustmentSuggestionDTO ofPeriod(
      @Nullable LocalDate startsOn, @Nullable LocalDate endsOn) {
    return new ProposalAdjustmentSuggestionDTO(null, null, startsOn, endsOn, null);
  }

  public static ProposalAdjustmentSuggestionDTO ofSchedule(
      @Nullable List<ProposalItemRequestDTO> students) {
    return new ProposalAdjustmentSuggestionDTO(null, null, null, null, students);
  }
}
