package br.com.vanep.proposal.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.proposal.dto.PendingCredentialResponseDTO;
import br.com.vanep.proposal.dto.ProposalContractResponseDTO;
import br.com.vanep.proposal.dto.ProposalResponseDTO;
import br.com.vanep.proposal.dto.ProposalSummaryResponseDTO;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.model.ProposalItemModel;
import br.com.vanep.proposal.model.ProposalModel;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.mapper.InstallmentMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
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
    assertThat(summary.contract()).isNull();
  }

  @Test
  void onlyTheClientLearnsTheContractTheAcceptanceGenerated() {
    ProposalRepository.CurrentProposalRow accepted =
        row(
            ProposalStatus.ACCEPTED,
            BigDecimal.TEN,
            1,
            false,
            "contract",
            ContractStatus.CANCELLED,
            ContractCancelReason.CONTRACTED_ELSEWHERE);
    ProposalSummaryResponseDTO summary = mapper.toClientSummaryResponse(accepted, List.of());

    assertThat(mapper.toDriverSummaryResponse(accepted, List.of()).contract()).isNull();
    assertThat(summary.contract())
        .isEqualTo(
            new ProposalContractResponseDTO(
                "contract", ContractStatus.CANCELLED, ContractCancelReason.CONTRACTED_ELSEWHERE));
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
  void clientViewCarriesSchoolPickupAndWaitToleranceWithoutDependentAge() {
    ServiceRequestModel request = serviceRequestWithLucas();
    ProposalModel proposal = proposalOf(request, 10, 21L);
    AddressResponseDTO schoolAddress = address("school-addr", "Avenida Brasil", "Guanabara");
    AddressResponseDTO pickupAddress = address("pickup-addr", "Rua das Flores", "Cambuí");

    ProposalResponseDTO response =
        mapper.toClientResponse(
            proposal,
            request,
            Map.of(21L, "lucas"),
            Map.of(7L, schoolAddress),
            Map.of(21L, pickupAddress),
            List.of(),
            null,
            List.of());

    assertThat(response.driverWaitToleranceMinutes()).isEqualTo(10);
    assertThat(response.items()).hasSize(1);
    ProposalResponseDTO.Item item = response.items().getFirst();
    assertThat(item.dependentToken()).isEqualTo("lucas");
    assertThat(item.dependentName()).isEqualTo("Lucas Souza");
    assertThat(item.dependentFirstName()).isEqualTo("Lucas");
    assertThat(item.dependentAge()).isNull();
    assertThat(item.schoolName()).isEqualTo("Escola Municipal");
    assertThat(item.schoolAddress()).isEqualTo(schoolAddress);
    assertThat(item.pickupNeighborhood()).isEqualTo("Cambuí");
    assertThat(item.pickupCityName()).isEqualTo("Campinas");
    assertThat(item.pickupStateUf()).isEqualTo("SP");
    assertThat(item.pickupAddress()).isEqualTo(pickupAddress);
  }

  @Test
  void driverViewCarriesSchoolSummaryAndDependentAgeWithoutFullNameOrPickupAddress() {
    ServiceRequestModel request = serviceRequestWithLucas();
    ProposalModel proposal = proposalOf(request, 10, 21L);
    AddressResponseDTO schoolAddress = address("school-addr", "Avenida Brasil", "Guanabara");

    ProposalResponseDTO response =
        mapper.toDriverResponse(
            proposal,
            request,
            Map.of(21L, "lucas"),
            Map.of(7L, schoolAddress),
            LocalDate.of(2026, 10, 21),
            List.of(),
            "van",
            null,
            List.of());

    assertThat(response.driverWaitToleranceMinutes()).isEqualTo(10);
    assertThat(response.items()).hasSize(1);
    ProposalResponseDTO.Item item = response.items().getFirst();
    assertThat(item.dependentToken()).isEqualTo("lucas");
    assertThat(item.dependentName()).isNull();
    assertThat(item.dependentFirstName()).isEqualTo("Lucas");
    assertThat(item.dependentAge()).isEqualTo(8);
    assertThat(item.schoolName()).isEqualTo("Escola Municipal");
    assertThat(item.schoolAddress()).isEqualTo(schoolAddress);
    assertThat(item.pickupNeighborhood()).isEqualTo("Cambuí");
    assertThat(item.pickupCityName()).isEqualTo("Campinas");
    assertThat(item.pickupStateUf()).isEqualTo("SP");
    assertThat(item.pickupAddress()).isNull();
  }

  @Test
  void itemWithoutMatchingRequestItemAndDriverWithoutWaitToleranceReturnNullFields() {
    ServiceRequestModel request = serviceRequestWithLucas();
    ProposalModel proposal = proposalOf(request, null, 999L);

    ProposalResponseDTO clientView =
        mapper.toClientResponse(
            proposal, request, Map.of(), Map.of(), Map.of(), List.of(), null, List.of());
    ProposalResponseDTO driverView =
        mapper.toDriverResponse(
            proposal,
            request,
            Map.of(),
            Map.of(),
            LocalDate.of(2026, 10, 21),
            List.of(),
            "van",
            null,
            List.of());

    for (ProposalResponseDTO view : List.of(clientView, driverView)) {
      assertThat(view.driverWaitToleranceMinutes()).isNull();
      ProposalResponseDTO.Item item = view.items().getFirst();
      assertThat(item.dependentToken()).isNull();
      assertThat(item.dependentName()).isNull();
      assertThat(item.dependentFirstName()).isNull();
      assertThat(item.dependentAge()).isNull();
      assertThat(item.schoolName()).isNull();
      assertThat(item.schoolAddress()).isNull();
      assertThat(item.pickupNeighborhood()).isNull();
      assertThat(item.pickupCityName()).isNull();
      assertThat(item.pickupStateUf()).isNull();
      assertThat(item.pickupAddress()).isNull();
    }
  }

  private ServiceRequestModel serviceRequestWithLucas() {
    ServiceRequestModel request = new ServiceRequestModel();
    request.setToken("request");
    ServiceRequestItemModel item = new ServiceRequestItemModel();
    item.setId(1L);
    item.setDependentId(21L);
    item.setSchoolId(7L);
    item.setSnapshot(
        new ServiceRequestItemModel.Snapshot(
            ServiceRequestItemModel.Snapshot.CURRENT_VERSION,
            new ServiceRequestItemModel.Snapshot.Dependent(
                "Lucas Souza", LocalDate.of(2018, 7, 21)),
            new ServiceRequestItemModel.Snapshot.School("Escola Municipal"),
            new ServiceRequestItemModel.Snapshot.Pickup("Campinas", "SP", "Cambuí")));
    request.addItem(item);
    return request;
  }

  private ProposalModel proposalOf(
      ServiceRequestModel request, Integer waitToleranceMinutes, Long dependentId) {
    DriverModel driver = new DriverModel();
    driver.setWaitToleranceMinutes(waitToleranceMinutes);
    ClientDriverModel link = new ClientDriverModel();
    link.setToken("link");
    link.setClient(new ClientModel());
    link.setDriver(driver);

    ProposalModel proposal = new ProposalModel();
    proposal.setToken("proposal");
    proposal.setClientDriver(link);
    proposal.setServiceRequest(request);
    proposal.setVersion(1);
    proposal.setStatus(ProposalStatus.SENT);
    proposal.setValidUntil(VALID_UNTIL);
    proposal.setStartsOn(STARTS_ON);
    proposal.setEndsOn(STARTS_ON.plusMonths(10));
    proposal.setTotalAmount(new BigDecimal("4200.00"));
    proposal.setInstallments(10);
    proposal.setDueDay(5);
    proposal.setEnrollmentFee(new BigDecimal("100.00"));
    proposal.setAdjustmentPolicy(AdjustmentPolicy.NONE);
    proposal.setCancellationPolicy(CancellationPolicy.NOTICE_30_DAYS);
    proposal.setSnapshot(
        new ProposalModel.Snapshot(
            ProposalModel.Snapshot.CURRENT_VERSION,
            new ProposalModel.Snapshot.Vehicle(
                "VAN1A23", "Renault", "Master", 2022, "Branca", 15)));
    ProposalItemModel item = new ProposalItemModel();
    item.setId(10L);
    item.setDependentId(dependentId);
    item.setSchedule(new ScheduleModel());
    proposal.addItem(item);
    return proposal;
  }

  private AddressResponseDTO address(String token, String street, String neighborhood) {
    return new AddressResponseDTO(
        token,
        "13073000",
        street,
        "500",
        null,
        neighborhood,
        "city-campinas",
        "Campinas",
        "SP",
        null,
        null,
        true,
        VALID_UNTIL);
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
    return row(status, totalAmount, installments, hasAdjustments, null, null, null);
  }

  private ProposalRepository.CurrentProposalRow row(
      ProposalStatus status,
      BigDecimal totalAmount,
      int installments,
      boolean hasAdjustments,
      @Nullable String contractToken,
      @Nullable ContractStatus contractStatus,
      @Nullable ContractCancelReason contractCancelReason) {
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

      @Override
      public @Nullable String getContractToken() {
        return contractToken;
      }

      @Override
      public @Nullable ContractStatus getContractStatus() {
        return contractStatus;
      }

      @Override
      public @Nullable ContractCancelReason getContractCancelReason() {
        return contractCancelReason;
      }
    };
  }
}
