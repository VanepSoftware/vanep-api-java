package br.com.vanep.contractdocument.dto;

import br.com.vanep.contractdocument.enums.ContractSummaryClause;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ContractSummaryResponseDTO(
    String driverName,
    @Nullable Vehicle vehicle,
    List<Item> items,
    LocalDate startsOn,
    LocalDate endsOn,
    BigDecimal totalAmount,
    Integer installments,
    BigDecimal installmentAmount,
    BigDecimal lastInstallmentAmount,
    Integer dueDay,
    @Nullable BigDecimal enrollmentFee,
    List<Clause> clauses) {

  public record Vehicle(@Nullable String plate, @Nullable String model) {}

  public record Item(String dependentName, String schoolName, List<DayOfWeek> weekdays) {}

  public record Clause(ContractSummaryClause key, String title, String text) {}
}
