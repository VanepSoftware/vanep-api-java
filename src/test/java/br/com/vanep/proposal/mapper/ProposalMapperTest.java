package br.com.vanep.proposal.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.proposal.dto.PendingCredentialResponseDTO;
import br.com.vanep.proposal.dto.ProposalSummaryResponseDTO;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.shared.mapper.InstallmentMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProposalMapperTest {

  private static final Instant VALID_UNTIL = Instant.parse("2026-11-01T12:00:00Z");
  private static final Instant KEPT_AT = Instant.parse("2026-01-02T10:00:00Z");
  private static final LocalDate STARTS_ON = LocalDate.of(2027, 2, 1);

  private final ProposalMapper mapper =
      new ProposalMapper(new ScheduleMapper(), new InstallmentMapper());

  @Test
  void theSummaryCarriesTheTermsTheListShows() {
    ProposalSummaryResponseDTO summary =
        mapper.toDriverSummaryResponse(
            row(ProposalStatus.SENT, new BigDecimal("8000.00"), 10, false), List.of());

    assertThat(summary.token()).isEqualTo("proposal");
    assertThat(summary.version()).isEqualTo(2);
    assertThat(summary.status()).isEqualTo(ProposalStatus.SENT);
    assertThat(summary.totalAmount()).isEqualByComparingTo("8000.00");
    assertThat(summary.installments()).isEqualTo(10);
    assertThat(summary.installmentAmount()).isEqualByComparingTo("800.00");
    assertThat(summary.lastInstallmentAmount()).isEqualByComparingTo("800.00");
    assertThat(summary.validUntil()).isEqualTo(VALID_UNTIL);
    assertThat(summary.startsOn()).isEqualTo(STARTS_ON);
    assertThat(summary.hasPendingAdjustment()).isFalse();
    assertThat(summary.awaitingCredentials()).isFalse();
    assertThat(summary.pendingCredentials()).isEmpty();
  }

  @Test
  void onlyTheDriverLearnsWhichCredentialHoldsTheAcceptBack() {
    List<PendingCredentialResponseDTO> pending =
        List.of(new PendingCredentialResponseDTO(CredentialRequirement.CRIMINAL_RECORD, false));
    ProposalRepository.CurrentProposalRow sent = row(ProposalStatus.SENT, BigDecimal.TEN, 1, false);

    ProposalSummaryResponseDTO driver = mapper.toDriverSummaryResponse(sent, pending);
    ProposalSummaryResponseDTO client = mapper.toClientSummaryResponse(sent, pending);

    assertThat(driver.awaitingCredentials()).isTrue();
    assertThat(driver.pendingCredentials()).isEqualTo(pending);
    assertThat(client.awaitingCredentials()).isTrue();
    assertThat(client.pendingCredentials()).isNull();
  }

  @Test
  void anAdjustmentIsPendingOnlyWhileTheProposalIsSent() {
    assertThat(
            mapper
                .toDriverSummaryResponse(
                    row(ProposalStatus.SENT, BigDecimal.TEN, 1, true), List.of())
                .hasPendingAdjustment())
        .isTrue();
    assertThat(
            mapper
                .toDriverSummaryResponse(
                    row(ProposalStatus.ACCEPTED, BigDecimal.TEN, 1, true), List.of())
                .hasPendingAdjustment())
        .isFalse();
  }

  @Test
  void theKeptDateShowsOnlyWhileTheKeptProposalIsTheLatestAnswer() {
    assertThat(keptAtOf(ProposalStatus.SENT, false)).isEqualTo(KEPT_AT);
    assertThat(keptAtOf(ProposalStatus.SENT, true)).isNull();
    assertThat(keptAtOf(ProposalStatus.ACCEPTED, false)).isNull();
  }

  private Instant keptAtOf(ProposalStatus status, boolean hasAdjustments) {
    return mapper
        .toDriverSummaryResponse(row(status, BigDecimal.TEN, 1, hasAdjustments), List.of())
        .keptAt();
  }

  private ProposalRepository.CurrentProposalRow row(
      ProposalStatus status, BigDecimal totalAmount, int installments, boolean hasAdjustments) {
    return new ProposalRepository.CurrentProposalRow() {
      @Override
      public Long getServiceRequestId() {
        return 50L;
      }

      @Override
      public String getToken() {
        return "proposal";
      }

      @Override
      public Long getDriverId() {
        return 20L;
      }

      @Override
      public Long getVehicleId() {
        return 60L;
      }

      @Override
      public Integer getVersion() {
        return 2;
      }

      @Override
      public ProposalStatus getStatus() {
        return status;
      }

      @Override
      public BigDecimal getTotalAmount() {
        return totalAmount;
      }

      @Override
      public Integer getInstallments() {
        return installments;
      }

      @Override
      public Instant getValidUntil() {
        return VALID_UNTIL;
      }

      @Override
      public LocalDate getStartsOn() {
        return STARTS_ON;
      }

      @Override
      public boolean getHasAdjustments() {
        return hasAdjustments;
      }

      @Override
      public Instant getKeptAt() {
        return KEPT_AT;
      }
    };
  }
}
