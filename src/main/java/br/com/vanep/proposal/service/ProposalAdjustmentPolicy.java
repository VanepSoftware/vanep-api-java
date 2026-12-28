package br.com.vanep.proposal.service;

import br.com.vanep.proposal.dto.ProposalAdjustmentRequestDTO;
import br.com.vanep.proposal.dto.ProposalAdjustmentSuggestionDTO;
import br.com.vanep.proposal.dto.ProposalItemRequestDTO;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.enums.ProposalAdjustmentViolation;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class ProposalAdjustmentPolicy {

  public Optional<ProposalAdjustmentViolation> validate(ProposalAdjustmentRequestDTO request) {
    ProposalAdjustmentSuggestionDTO suggestion = request.suggestion();
    if (request.field() == ProposalAdjustmentField.OTHER) {
      return validateOther(suggestion, request.note());
    }
    if (suggestion == null) {
      return Optional.of(ProposalAdjustmentViolation.SUGGESTION_REQUIRED);
    }
    if (!hasOnlyTheAttributesOf(request.field(), suggestion)) {
      return Optional.of(ProposalAdjustmentViolation.SUGGESTION_MISMATCH);
    }
    return suggestion.students() != null && hasRepeatedStudent(suggestion.students())
        ? Optional.of(ProposalAdjustmentViolation.STUDENT_REPEATED)
        : Optional.empty();
  }

  Optional<ProposalAdjustmentViolation> validateOther(
      @Nullable ProposalAdjustmentSuggestionDTO suggestion, @Nullable String note) {
    if (suggestion != null) {
      return Optional.of(ProposalAdjustmentViolation.SUGGESTION_MISMATCH);
    }
    return StringUtils.hasText(note)
        ? Optional.empty()
        : Optional.of(ProposalAdjustmentViolation.NOTE_REQUIRED);
  }

  boolean hasOnlyTheAttributesOf(
      ProposalAdjustmentField field, ProposalAdjustmentSuggestionDTO suggestion) {
    return switch (field) {
      case PRICE ->
          suggestion.installmentAmount() != null
              && suggestion.equals(
                  ProposalAdjustmentSuggestionDTO.ofPrice(suggestion.installmentAmount()));
      case INSTALLMENTS ->
          suggestion.installments() != null
              && suggestion.equals(
                  ProposalAdjustmentSuggestionDTO.ofInstallments(suggestion.installments()));
      case PERIOD ->
          suggestion.startsOn() != null
              && suggestion.endsOn() != null
              && suggestion.equals(
                  ProposalAdjustmentSuggestionDTO.ofPeriod(
                      suggestion.startsOn(), suggestion.endsOn()));
      case SCHEDULE ->
          suggestion.students() != null
              && suggestion.equals(
                  ProposalAdjustmentSuggestionDTO.ofSchedule(suggestion.students()));
      case OTHER -> false;
    };
  }

  boolean hasRepeatedStudent(List<ProposalItemRequestDTO> students) {
    return students.stream().map(student -> student.dependentToken()).distinct().count()
        < students.size();
  }
}
