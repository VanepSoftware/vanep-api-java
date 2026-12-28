package br.com.vanep.contractdocument.mapper;

import br.com.vanep.contractdocument.dto.ContractSummaryResponseDTO;
import br.com.vanep.contractdocument.enums.ContractSummaryClause;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

@Component
public class ContractSummaryMapper {

  private final MessageSource messages;

  public ContractSummaryMapper(MessageSource messages) {
    this.messages = messages;
  }

  // Only from the snapshot, so the summary and the PDF never disagree.
  public ContractSummaryResponseDTO toResponse(
      ContractDocumentModel document, boolean showVehicle) {
    TermsSnapshot snapshot = document.getTermsSnapshot();
    TermsSnapshot.Terms terms = snapshot.terms();
    return new ContractSummaryResponseDTO(
        snapshot.driver().name(),
        showVehicle
            ? new ContractSummaryResponseDTO.Vehicle(
                snapshot.vehicle().plate(), snapshot.vehicle().model())
            : null,
        snapshot.items().stream()
            .map(
                item ->
                    new ContractSummaryResponseDTO.Item(
                        item.dependentName(),
                        item.schoolName(),
                        item.slots().stream().map(slot -> slot.weekday()).distinct().toList()))
            .toList(),
        terms.startsOn(),
        terms.endsOn(),
        terms.totalAmount(),
        terms.installments(),
        terms.installmentAmount(),
        terms.lastInstallmentAmount(),
        terms.dueDay(),
        hasFee(terms) ? terms.enrollmentFee() : null,
        clausesOf(document.getTemplate().getVersion(), terms));
  }

  List<ContractSummaryResponseDTO.Clause> clausesOf(int version, TermsSnapshot.Terms terms) {
    List<ContractSummaryResponseDTO.Clause> clauses = new ArrayList<>();
    clauses.add(clause(version, ContractSummaryClause.INSTALLMENTS, null));
    clauses.add(clause(version, ContractSummaryClause.LATE_PAYMENT, null));
    clauses.add(
        clause(version, ContractSummaryClause.CANCELLATION, terms.cancellationPolicy().name()));
    clauses.add(clause(version, ContractSummaryClause.ADJUSTMENT, terms.adjustmentPolicy().name()));
    clauses.add(clause(version, ContractSummaryClause.WITHDRAWAL, null));
    if (hasFee(terms)) {
      clauses.add(clause(version, ContractSummaryClause.ENROLLMENT_FEE, null));
    }
    return clauses;
  }

  ContractSummaryResponseDTO.Clause clause(
      int version, ContractSummaryClause key, @Nullable String menuOption) {
    String prefix =
        "contract.summary.v%d.%s".formatted(version, key.name().toLowerCase(Locale.ROOT));
    String textKey = menuOption == null ? prefix + ".text" : prefix + "." + menuOption + ".text";
    return new ContractSummaryResponseDTO.Clause(key, message(prefix + ".title"), message(textKey));
  }

  boolean hasFee(TermsSnapshot.Terms terms) {
    return terms.enrollmentFee() != null && terms.enrollmentFee().compareTo(BigDecimal.ZERO) > 0;
  }

  String message(String key) {
    return messages.getMessage(key, null, LocaleContextHolder.getLocale());
  }
}
