package br.com.vanep.proposal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.ContractPdfService;
import br.com.vanep.contracttemplate.exception.ContractTemplateChangedException;
import br.com.vanep.contracttemplate.service.ContractTemplateService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.proposal.controller.ProposalControllerFixtures;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.dto.ProposalCreateRequestDTO;
import br.com.vanep.proposal.dto.ProposalItemRequestDTO;
import br.com.vanep.proposal.dto.ProposalResponseDTO;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.vehicle.model.VehicleModel;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ProposalAcceptRollbackTest {

  @Autowired private ApplicationContext context;
  @Autowired private ProposalService proposals;
  @Autowired private JdbcTemplate jdbc;
  @MockitoBean private ContractPdfService pdfs;
  @MockitoSpyBean private ContractTemplateService templates;
  @MockitoSpyBean private ContractDocumentRepository documents;

  private ServiceRequestControllerFixtures fixtures;
  private ProposalControllerFixtures proposalFixtures;
  private ClientModel ana;
  private DependentModel lucas;
  private String proposalToken;

  @BeforeEach
  void setUp() {
    fixtures = new ServiceRequestControllerFixtures(context);
    proposalFixtures = new ProposalControllerFixtures(context);
    ana = fixtures.createReadyClient("Ana Souza", "ana@vanep.com", "11144477735");
    DriverModel carlos =
        fixtures.createAvailableDriver("Carlos Lima", "carlos@vanep.com", "52998224725");
    lucas = fixtures.createDependentGoingEveryWeekday(ana, "Lucas Souza", LocalDate.of(2016, 5, 4));
    VehicleModel van = proposalFixtures.createVehicle(carlos, "VAN1A23");
    proposalFixtures.publishContractTemplate();
    String requestToken = fixtures.sendRequest(ana, carlos, lucas);
    proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
  }

  @Test
  void aTamperedTemplateRollsBackEverythingIncludingThePrintingJob() {
    jdbc.update("update contract_template set body_sha256 = ?", "0".repeat(64));

    assertThatThrownBy(
            () ->
                proposals.accept(
                    ana.getUser().getToken(),
                    proposalToken,
                    new ProposalAcceptRequestDTO(true),
                    false))
        .isInstanceOf(ContractTemplateChangedException.class);

    assertNothingPersisted();
  }

  @Test
  void aFailureSavingTheDocumentRollsBackProposalContractAndJob() {
    doThrow(new IllegalStateException("database broke")).when(documents).save(any());

    assertThatThrownBy(
            () ->
                proposals.accept(
                    ana.getUser().getToken(),
                    proposalToken,
                    new ProposalAcceptRequestDTO(true),
                    false))
        .isInstanceOf(IllegalStateException.class);

    assertNothingPersisted();
  }

  @Test
  void acceptingCommitsPendingDocumentAndQueuesPrintingEvenWhenRendererIsBroken() {
    when(pdfs.render(any(), any())).thenThrow(new IllegalStateException("renderer broke"));
    List<String> filesBefore = jdbc.queryForList("select object_key from media_file", String.class);

    ProposalResponseDTO accepted =
        proposals.accept(
            ana.getUser().getToken(), proposalToken, new ProposalAcceptRequestDTO(true), false);

    assertThat(accepted.contractToken()).isNotBlank();
    assertThat(jdbc.queryForObject("select status from contract_document", String.class))
        .isEqualTo("PENDING");
    assertThat(jdbc.queryForObject("select pdf_sha256 from contract_document", String.class))
        .isNull();
    String docJobToken =
        jdbc.queryForObject("select render_job_token from contract_document", String.class);
    String queuedJobToken =
        jdbc.queryForObject(
            "select token from jobs where type = 'GENERATE_CONTRACT_PDF'", String.class);
    assertThat(queuedJobToken).isEqualTo(docJobToken);
    assertThat(jdbc.queryForList("select object_key from media_file", String.class))
        .isEqualTo(filesBefore);
    verify(templates, never()).renderHtml(any(), any());
    verify(pdfs, never()).render(any(), any());

    ClientModel bruno = fixtures.createReadyClient("Bruno Lima", "bruno@vanep.com", "39053344705");
    DriverModel fabio =
        fixtures.createAvailableDriver("Fabio Costa", "fabio@vanep.com", "98765432100");
    DependentModel clara =
        fixtures.createDependentGoingEveryWeekday(bruno, "Clara Lima", LocalDate.of(2017, 3, 2));
    VehicleModel van2 = proposalFixtures.createVehicle(fabio, "VAN2B34");
    String request2 = fixtures.sendRequest(bruno, fabio, clara);
    String proposal2 = proposalFixtures.sendProposal(fabio, request2, van2, clara);

    ProposalResponseDTO secondAccepted =
        proposals.accept(
            bruno.getUser().getToken(), proposal2, new ProposalAcceptRequestDTO(true), false);
    assertThat(secondAccepted.contractToken()).isNotBlank();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from jobs where type = 'GENERATE_CONTRACT_PDF'", Integer.class))
        .isEqualTo(2);
  }

  @Test
  void acceptingWithAnotherDriverAllowsNextYearAndOtherLegButRefusesOverlappingTerms() {
    DriverModel fabio =
        fixtures.createAvailableDriver("Fabio Costa", "fabio@vanep.com", "98765432100");
    VehicleModel vanFabio = proposalFixtures.createVehicle(fabio, "VAN2B34");
    DriverModel diego =
        fixtures.createAvailableDriver("Diego Silva", "diego@vanep.com", "39053344705");
    VehicleModel vanDiego = proposalFixtures.createVehicle(diego, "VAN3C45");

    // Both requests are sent before the first contract is signed (multi-driver negotiation).
    String requestFabio = fixtures.sendRequest(ana, fabio, lucas);
    String requestDiego = fixtures.sendRequest(ana, diego, lucas);

    String firstContract =
        proposals
            .accept(
                ana.getUser().getToken(), proposalToken, new ProposalAcceptRequestDTO(true), false)
            .contractToken();
    LocalDate firstStart = LocalDate.now().plusDays(1);
    LocalDate firstEnd = firstStart.plusMonths(6);
    jdbc.update(
        "update contract set status = 'ACTIVE', starts_on = ?, ends_on = ? where token = ?",
        firstStart,
        firstEnd,
        firstContract);

    String overlappingProposal =
        sendSingleSlotProposal(
            fabio,
            requestFabio,
            vanFabio,
            firstEnd.minusDays(5),
            firstEnd.plusMonths(4),
            RouteLeg.OUTBOUND);

    assertThatThrownBy(
            () ->
                proposals.accept(
                    ana.getUser().getToken(),
                    overlappingProposal,
                    new ProposalAcceptRequestDTO(true),
                    false))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode().value()).isEqualTo(409);
              assertThat(error.getCode()).isEqualTo("proposal.accept.slot_taken");
            });
    assertThat(
            jdbc.queryForObject(
                "select status from proposal where token = ?", String.class, overlappingProposal))
        .isEqualTo("SENT");
    assertThat(jdbc.queryForObject("select count(*) from contract", Integer.class)).isEqualTo(1);

    String nextYearProposal =
        sendSingleSlotProposal(
            fabio,
            requestFabio,
            vanFabio,
            firstEnd.plusDays(1),
            firstEnd.plusMonths(6),
            RouteLeg.OUTBOUND);
    ProposalResponseDTO acceptedNextYear =
        proposals.accept(
            ana.getUser().getToken(), nextYearProposal, new ProposalAcceptRequestDTO(true), false);
    assertThat(acceptedNextYear.contractToken()).isNotBlank();

    jdbc.update("delete from schedule_slot where leg = 'RETURN'");
    String otherLegProposal =
        sendSingleSlotProposal(
            diego, requestDiego, vanDiego, firstStart, firstEnd, RouteLeg.RETURN);
    ProposalResponseDTO acceptedOtherLeg =
        proposals.accept(
            ana.getUser().getToken(), otherLegProposal, new ProposalAcceptRequestDTO(true), false);
    assertThat(acceptedOtherLeg.contractToken()).isNotBlank();
  }

  private String sendSingleSlotProposal(
      DriverModel driver,
      String requestToken,
      VehicleModel van,
      LocalDate startsOn,
      LocalDate endsOn,
      RouteLeg leg) {
    ScheduleSlotRequestDTO slot =
        new ScheduleSlotRequestDTO(
            DayOfWeek.MONDAY,
            leg,
            leg == RouteLeg.OUTBOUND ? OperationShift.MORNING : OperationShift.AFTERNOON,
            leg == RouteLeg.OUTBOUND ? LocalTime.of(6, 40) : LocalTime.of(12, 10));
    return proposals
        .send(
            driver.getUser().getToken(),
            requestToken,
            new ProposalCreateRequestDTO(
                startsOn,
                endsOn,
                new BigDecimal("4200.00"),
                10,
                5,
                BigDecimal.ZERO,
                AdjustmentPolicy.NONE,
                CancellationPolicy.NOTICE_30_DAYS,
                van.getToken(),
                null,
                null,
                List.of(new ProposalItemRequestDTO(lucas.getToken(), List.of(slot)))))
        .token();
  }

  private void assertNothingPersisted() {
    assertThat(jdbc.queryForObject("select status from proposal", String.class)).isEqualTo("SENT");
    assertThat(jdbc.queryForObject("select status from service_request", String.class))
        .isEqualTo("ANSWERED");
    for (String table : List.of("contract", "contract_item", "contract_document")) {
      assertThat(jdbc.queryForObject("select count(*) from " + table, Integer.class))
          .as(table)
          .isZero();
    }
    assertThat(
            jdbc.queryForObject(
                "select count(*) from jobs where type = 'GENERATE_CONTRACT_PDF'", Integer.class))
        .isZero();
  }
}
