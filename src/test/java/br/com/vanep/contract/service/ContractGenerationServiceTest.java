package br.com.vanep.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.dto.ContractGenerationRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.service.ContractDocumentService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.error.ApiProblemException;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractGenerationServiceTest {

  private static final List<ScheduleSlotRequestDTO> SLOTS =
      List.of(
          new ScheduleSlotRequestDTO(
              DayOfWeek.MONDAY, RouteLeg.OUTBOUND, OperationShift.MORNING, LocalTime.of(6, 40)));

  @Mock private ContractService contractService;
  @Mock private ContractRepository contracts;
  @Mock private ClientDriverRepository links;
  @Mock private DependentRepository dependents;
  @Mock private ContractDocumentService documents;

  private ContractGenerationService service;
  private ClientDriverModel link;
  private DependentModel lucas;
  private DependentModel marina;

  @BeforeEach
  void setUp() {
    service =
        new ContractGenerationService(contractService, contracts, links, dependents, documents);
    link = new ClientDriverModel();
    link.setId(3L);
    link.setToken("link");
    when(links.lockByToken("link")).thenReturn(Optional.of(link));
    lucas = dependent(21L);
    marina = dependent(22L);
    when(dependents.lockByIdIn(List.of(21L, 22L))).thenReturn(List.of(lucas, marina));
    when(contractService.buildItem(any(), any(), any()))
        .thenAnswer(
            call -> {
              ContractItemModel item = new ContractItemModel();
              item.setDependentId(call.<DependentModel>getArgument(1).getId());
              item.setSchedule(new ScheduleModel());
              return item;
            });
    when(contracts.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
  }

  @Test
  void generatesAContractAwaitingSignaturesWithTheVanAndOneItemPerDependent() {
    ArgumentCaptor<ContractModel> saved = ArgumentCaptor.forClass(ContractModel.class);

    service.generate(request());

    verify(contracts).saveAndFlush(saved.capture());
    ContractModel contract = saved.getValue();
    assertThat(contract.getStatus()).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(contract.getClientDriver()).isSameAs(link);
    assertThat(contract.getVehicleId()).isEqualTo(60L);
    assertThat(contract.isDigitalSignature()).isTrue();
    assertThat(contract.getTotalAmount()).isEqualByComparingTo("4200.00");
    assertThat(contract.getItems())
        .extracting(item -> item.getDependentId())
        .containsExactly(21L, 22L);
    verify(contractService).buildItem(link, lucas, SLOTS);
    verify(contractService, times(2))
        .collidesWithSignedContract(
            any(), eq(LocalDate.of(2027, 2, 1)), eq(LocalDate.of(2027, 12, 15)));
    verify(contractService).ensureLinkCanBeContracted(link);
    verify(contractService).recomputeLinkStatus(link);
    verify(documents).createPending(contract, request());
  }

  @Test
  void aSlotAlreadySignedForADependentInAnOverlappingTermRefusesTheAcceptance() {
    when(contractService.collidesWithSignedContract(
            any(), eq(LocalDate.of(2027, 2, 1)), eq(LocalDate.of(2027, 12, 15))))
        .thenReturn(true);

    assertThatThrownBy(() -> service.generate(request()))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> assertThat(error.getMessageKey()).isEqualTo("proposal.accept.slot_taken"));
    verify(contracts, never()).saveAndFlush(any());
    verify(documents, never()).createPending(any(), any());
  }

  @Test
  void acceptingAProposalForNextYearPassesTheNewTermAndGeneratesTheContract() {
    ContractGenerationRequestDTO nextYear =
        request(LocalDate.of(2028, 2, 1), LocalDate.of(2028, 12, 15));
    when(contractService.collidesWithSignedContract(
            any(), eq(LocalDate.of(2027, 2, 1)), eq(LocalDate.of(2027, 12, 15))))
        .thenReturn(true);

    ContractModel generated = service.generate(nextYear);

    assertThat(generated.getStartsOn()).isEqualTo(LocalDate.of(2028, 2, 1));
    assertThat(generated.getEndsOn()).isEqualTo(LocalDate.of(2028, 12, 15));
    verify(contractService, times(2))
        .collidesWithSignedContract(
            any(), eq(LocalDate.of(2028, 2, 1)), eq(LocalDate.of(2028, 12, 15)));
    verify(contracts).saveAndFlush(generated);
    verify(documents).createPending(generated, nextYear);
  }

  @Test
  void aDependentThatIsGoneIsNeverSilentlyDropped() {
    when(dependents.lockByIdIn(List.of(21L, 22L))).thenReturn(List.of(lucas));

    assertThatThrownBy(() -> service.generate(request())).isInstanceOf(IllegalStateException.class);
    verify(contracts, never()).saveAndFlush(any());
  }

  private ContractGenerationRequestDTO request() {
    return request(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 12, 15));
  }

  private ContractGenerationRequestDTO request(LocalDate startsOn, LocalDate endsOn) {
    Instant acceptedAt = Instant.parse("2027-01-10T15:20:00Z");
    return new ContractGenerationRequestDTO(
        "link",
        startsOn,
        endsOn,
        new BigDecimal("4200.00"),
        12,
        5,
        BigDecimal.ZERO,
        AdjustmentPolicy.NONE,
        CancellationPolicy.NOTICE_30_DAYS,
        60L,
        new ContractGenerationRequestDTO.Vehicle(
            "VAN1A23", "Renault", "Master", 2022, "Branca", 15),
        List.of(
            new ContractGenerationRequestDTO.Item(21L, SLOTS),
            new ContractGenerationRequestDTO.Item(22L, SLOTS)),
        List.of(),
        new ContractGenerationRequestDTO.Proposal("proposal", 2, acceptedAt),
        acceptedAt,
        true);
  }

  private DependentModel dependent(Long id) {
    DependentModel dependent = new DependentModel();
    dependent.setId(id);
    return dependent;
  }
}
