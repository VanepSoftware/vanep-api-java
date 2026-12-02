package br.com.vanep.contractdocument.dto;

import br.com.vanep.contractdocument.enums.ContractSummaryClause;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

public record ContractSummaryResponseDTO(
    String driverName,
    Vehicle vehicle,
    List<Item> items,
    LocalDate startsOn,
    LocalDate endsOn,
    BigDecimal totalAmount,
    Integer installments,
    BigDecimal installmentAmount,
    BigDecimal lastInstallmentAmount,
    Integer dueDay,
    BigDecimal enrollmentFee,
    List<Clause> clauses) {

  public record Vehicle(String plate, String model) {}

  public record Item(String dependentName, String schoolName, List<DayOfWeek> weekdays) {}

  public record Clause(ContractSummaryClause key, String title, String text) {}
}
