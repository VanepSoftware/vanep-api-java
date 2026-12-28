package br.com.vanep.proposal.model;

import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "proposal_adjustment")
@Getter
@Setter
public class ProposalAdjustmentModel {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "proposal_id", nullable = false, updatable = false)
  private Long proposalId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16, updatable = false)
  private ProposalAdjustmentField field;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(updatable = false, columnDefinition = "jsonb")
  private @Nullable Suggestion suggestion;

  @Column(length = 500, updatable = false)
  private @Nullable String note;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "answered_at")
  private @Nullable Instant answeredAt;

  // "type" exists only in the stored JSON: it tells which record to read back.
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
  @JsonSubTypes({
    @JsonSubTypes.Type(value = Suggestion.Price.class, name = "PRICE"),
    @JsonSubTypes.Type(value = Suggestion.Installments.class, name = "INSTALLMENTS"),
    @JsonSubTypes.Type(value = Suggestion.Period.class, name = "PERIOD"),
    @JsonSubTypes.Type(value = Suggestion.Schedule.class, name = "SCHEDULE")
  })
  public sealed interface Suggestion {
    record Price(BigDecimal installmentAmount) implements Suggestion {}

    record Installments(Integer installments) implements Suggestion {}

    record Period(LocalDate startsOn, LocalDate endsOn) implements Suggestion {}

    record Schedule(List<Student> students) implements Suggestion {}

    record Student(Long dependentId, List<Slot> slots) {}

    record Slot(DayOfWeek weekday, RouteLeg leg, OperationShift shift, LocalTime pickupTime) {}
  }
}
