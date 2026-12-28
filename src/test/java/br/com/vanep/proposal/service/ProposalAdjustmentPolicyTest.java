package br.com.vanep.proposal.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.proposal.dto.ProposalAdjustmentRequestDTO;
import br.com.vanep.proposal.dto.ProposalAdjustmentSuggestionDTO;
import br.com.vanep.proposal.dto.ProposalItemRequestDTO;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.enums.ProposalAdjustmentViolation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ProposalAdjustmentPolicyTest {

  private static final LocalDate STARTS_ON = LocalDate.of(2027, 2, 1);
  private static final ProposalItemRequestDTO LUCAS =
      new ProposalItemRequestDTO("lucas", List.of());
  private static final Map<ProposalAdjustmentField, ProposalAdjustmentSuggestionDTO> SUGGESTIONS =
      Map.of(
          ProposalAdjustmentField.PRICE,
          ProposalAdjustmentSuggestionDTO.ofPrice(new BigDecimal("300.00")),
          ProposalAdjustmentField.INSTALLMENTS,
          ProposalAdjustmentSuggestionDTO.ofInstallments(10),
          ProposalAdjustmentField.PERIOD,
          ProposalAdjustmentSuggestionDTO.ofPeriod(STARTS_ON, STARTS_ON.plusMonths(9)),
          ProposalAdjustmentField.SCHEDULE,
          ProposalAdjustmentSuggestionDTO.ofSchedule(List.of(LUCAS)));

  private final ProposalAdjustmentPolicy policy = new ProposalAdjustmentPolicy();

  @ParameterizedTest
  @EnumSource(ProposalAdjustmentField.class)
  void eachFieldTakesOnlyItsOwnSuggestion(ProposalAdjustmentField field) {
    SUGGESTIONS.forEach(
        (owner, suggestion) ->
            assertThat(validate(field, suggestion, "Cabe?"))
                .as("%s with the suggestion of %s", field, owner)
                .isEqualTo(
                    field == owner
                        ? Optional.empty()
                        : Optional.of(ProposalAdjustmentViolation.SUGGESTION_MISMATCH)));
  }

  @ParameterizedTest
  @EnumSource(
      value = ProposalAdjustmentField.class,
      names = "OTHER",
      mode = EnumSource.Mode.EXCLUDE)
  void theNoteDoesNotReplaceTheSuggestion(ProposalAdjustmentField field) {
    assertThat(validate(field, null, "Cabe?"))
        .contains(ProposalAdjustmentViolation.SUGGESTION_REQUIRED);
    assertThat(validate(field, ProposalAdjustmentSuggestionDTO.ofPrice(null), "Cabe?"))
        .contains(ProposalAdjustmentViolation.SUGGESTION_MISMATCH);
  }

  @Test
  void aSuggestionWithAttributesOfTwoFieldsIsRefused() {
    assertThat(
            validate(
                ProposalAdjustmentField.PRICE,
                new ProposalAdjustmentSuggestionDTO(BigDecimal.TEN, 10, null, null, null),
                null))
        .contains(ProposalAdjustmentViolation.SUGGESTION_MISMATCH);
  }

  @Test
  void aPeriodNeedsBothDates() {
    assertThat(
            validate(
                ProposalAdjustmentField.PERIOD,
                ProposalAdjustmentSuggestionDTO.ofPeriod(STARTS_ON, null),
                null))
        .contains(ProposalAdjustmentViolation.SUGGESTION_MISMATCH);
  }

  @Test
  void otherIsExplainedInTheNote() {
    assertThat(validate(ProposalAdjustmentField.OTHER, null, "Tem vaga?")).isEmpty();
    assertThat(validate(ProposalAdjustmentField.OTHER, null, "  "))
        .contains(ProposalAdjustmentViolation.NOTE_REQUIRED);
  }

  @Test
  void aStudentAppearsOnce() {
    assertThat(
            validate(
                ProposalAdjustmentField.SCHEDULE,
                ProposalAdjustmentSuggestionDTO.ofSchedule(List.of(LUCAS, LUCAS)),
                null))
        .contains(ProposalAdjustmentViolation.STUDENT_REPEATED);
  }

  private Optional<ProposalAdjustmentViolation> validate(
      ProposalAdjustmentField field, ProposalAdjustmentSuggestionDTO suggestion, String note) {
    return policy.validate(new ProposalAdjustmentRequestDTO(field, suggestion, note));
  }
}
