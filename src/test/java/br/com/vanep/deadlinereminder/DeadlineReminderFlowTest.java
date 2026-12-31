package br.com.vanep.deadlinereminder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.service.DeadlineReminderService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandlerRegistry;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.repository.JobRepository;
import br.com.vanep.job.service.JobService;
import br.com.vanep.job.worker.JobWorker;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.repository.NotificationRepository;
import br.com.vanep.notification.service.PushNotificationService;
import br.com.vanep.proposal.controller.ProposalControllerFixtures;
import br.com.vanep.proposal.dto.ProposalCreateRequestDTO;
import br.com.vanep.proposal.dto.ProposalItemRequestDTO;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.vehicle.model.VehicleModel;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Import(DeadlineReminderFlowTest.MutableClockConfig.class)
class DeadlineReminderFlowTest {

  private static final Instant MONDAY_10AM_SP = Instant.parse("2026-12-28T13:00:00Z");

  @TestConfiguration
  static class MutableClockConfig {
    @Bean
    @Primary
    MutableClock mutableClock() {
      return new MutableClock(MONDAY_10AM_SP);
    }
  }

  static class MutableClock extends Clock {
    private final AtomicReference<Instant> current;

    MutableClock(Instant initial) {
      this.current = new AtomicReference<>(initial);
    }

    void set(Instant instant) {
      current.set(instant);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current.get();
    }
  }

  @MockitoBean private PushNotificationService push;
  @Autowired private MutableClock clock;
  @Autowired private ApplicationContext context;
  @Autowired private DeadlineReminderService reminders;
  @Autowired private ProposalService proposalService;
  @Autowired private NotificationRepository notifications;
  @Autowired private JobRepository jobs;
  @Autowired private ProposalRepository proposals;
  @Autowired private ServiceRequestRepository serviceRequests;
  @Autowired private JobService jobService;
  @Autowired private JobHandlerRegistry handlers;
  @Autowired private TransactionTemplate transactions;

  private ServiceRequestControllerFixtures fixtures;
  private ProposalControllerFixtures proposalFixtures;
  private ClientModel maria;
  private DependentModel pedro;
  private DriverModel carlos;
  private VehicleModel carlosVan;

  @BeforeEach
  void setUp() {
    clock.set(MONDAY_10AM_SP);
    fixtures = new ServiceRequestControllerFixtures(context);
    proposalFixtures = new ProposalControllerFixtures(context);
    maria = fixtures.createReadyClient("Maria Oliveira", "maria@vanep.com", "11144477735");
    pedro = fixtures.createDependentGoingEveryWeekday(maria, "Pedro", LocalDate.of(2016, 5, 4));
    carlos = fixtures.createAvailableDriver("Carlos Souza", "carlos@vanep.com", "52998224725");
    carlosVan = proposalFixtures.createVehicle(carlos, "VAN1A23");
  }

  @Test
  void reopenedRequestDropsEarlierReminderAndOnlySecondReminderNotifiesDriver() {
    String requestToken = fixtures.sendRequest(maria, carlos, pedro);
    assertThat(reminderJobs()).hasSize(1);
    assertThat(reminderJobs().getFirst().getRunAt())
        .isEqualTo(MONDAY_10AM_SP.plus(Duration.ofHours(48)));

    // Carlos sends a proposal valid for 3 days, then withdraws it on Tuesday 10:00 SP.
    clock.set(MONDAY_10AM_SP.plus(Duration.ofHours(2)));
    String proposalToken = sendProposalWithValidDays(requestToken, 3);
    assertThat(reminderJobs()).hasSize(2);

    Instant tuesday10am = MONDAY_10AM_SP.plus(Duration.ofHours(24));
    clock.set(tuesday10am);
    proposalService.withdraw(carlos.getUser().getToken(), proposalToken);
    assertThat(reminderJobs()).hasSize(3);

    notifications.deleteAll();
    jobs.deleteAll(
        jobs.findAll().stream()
            .filter(job -> !JobType.REMIND_DEADLINE.name().equals(job.getType()))
            .toList());

    // Wednesday 10:01 SP: first request job is due, but request deadline moved to Friday 10:00 SP.
    clock.set(MONDAY_10AM_SP.plus(Duration.ofHours(48)).plusSeconds(60));
    newWorker().runGeneralCycle();

    assertThat(notifications.findAll()).isEmpty();

    // Thursday 10:01 SP: second request job (reopened) and withdrawn proposal job are due;
    // only the reopened request job notifies Carlos, with no e-mail.
    clock.set(tuesday10am.plus(Duration.ofHours(48)).plusSeconds(60));
    newWorker().runGeneralCycle();

    assertThat(notifications.findAll())
        .singleElement()
        .satisfies(
            notice -> {
              assertThat(notice.getUserId()).isEqualTo(carlos.getUser().getId());
              assertThat(notice.getType()).isEqualTo(NotificationType.SERVICE_REQUEST_EXPIRING);
              assertThat(notice.getTitle()).isEqualTo("Pedido quase vencendo");
              assertThat(notice.getBody()).isEqualTo("Maria · até 01/01");
              assertThat(notice.getData())
                  .containsEntry("serviceRequestToken", requestToken)
                  .containsEntry(
                      "deeplink", "http://localhost:3000/deeplink/solicitacoes/" + requestToken);
            });
    assertThat(jobs.findAll())
        .extracting(job -> job.findJobType().orElseThrow())
        .containsExactly(JobType.SEND_PUSH);
  }

  @Test
  void expiredProposalReopensTheRequestAndSchedulesItsNewReminder() {
    String requestToken = fixtures.sendRequest(maria, carlos, pedro);
    String proposalToken = sendProposalWithValidDays(requestToken, 1);
    jobs.deleteAll();
    Instant sweepAt = MONDAY_10AM_SP.plus(Duration.ofHours(24)).plusSeconds(60);
    clock.set(sweepAt);

    assertThat(proposalService.expireOverdue(sweepAt, 10)).isEqualTo(1);

    assertThat(proposals.findByToken(proposalToken).orElseThrow().getStatus())
        .isEqualTo(ProposalStatus.EXPIRED);
    ServiceRequestModel request = serviceRequests.findByToken(requestToken).orElseThrow();
    assertThat(request.getStatus()).isEqualTo(ServiceRequestStatus.OPEN);
    assertThat(request.getExpiresAt()).isEqualTo(sweepAt.plus(Duration.ofHours(72)));
    assertThat(reminderJobs())
        .singleElement()
        .satisfies(
            job -> {
              assertThat(job.getRunAt()).isEqualTo(sweepAt.plus(Duration.ofHours(48)));
              assertThat(job.getPayload().toString()).contains(requestToken);
            });
  }

  @Test
  void oneDayProposalSchedulesNoReminder() {
    String requestToken = fixtures.sendRequest(maria, carlos, pedro);
    jobs.deleteAll();

    sendProposalWithValidDays(requestToken, 1);

    assertThat(reminderJobs()).isEmpty();
  }

  @Test
  void scheduleRequiresAnActiveTransactionAndRollsBackWithIt() {
    Instant deadline = MONDAY_10AM_SP.plus(Duration.ofHours(72));

    assertThatThrownBy(() -> reminders.schedule(DeadlineKind.SERVICE_REQUEST, "req-1", deadline))
        .isInstanceOf(IllegalTransactionStateException.class);

    transactions.executeWithoutResult(
        status -> {
          reminders.schedule(DeadlineKind.SERVICE_REQUEST, "req-1", deadline);
          status.setRollbackOnly();
        });

    assertThat(reminderJobs()).isEmpty();
  }

  private String sendProposalWithValidDays(String requestToken, int validDays) {
    LocalDate startsOn = LocalDate.now(TripService.SERVICE_ZONE).plusDays(15);
    return proposalService
        .send(
            carlos.getUser().getToken(),
            requestToken,
            new ProposalCreateRequestDTO(
                startsOn,
                startsOn.plusMonths(6),
                new BigDecimal("3600.00"),
                6,
                5,
                BigDecimal.ZERO,
                AdjustmentPolicy.NONE,
                CancellationPolicy.NOTICE_30_DAYS,
                carlosVan.getToken(),
                validDays,
                null,
                List.of(
                    new ProposalItemRequestDTO(
                        pedro.getToken(),
                        List.of(
                            new ScheduleSlotRequestDTO(
                                DayOfWeek.MONDAY,
                                RouteLeg.OUTBOUND,
                                OperationShift.MORNING,
                                LocalTime.of(6, 40)))))))
        .token();
  }

  private List<JobModel> reminderJobs() {
    return jobs.findAll().stream()
        .filter(job -> JobType.REMIND_DEADLINE.name().equals(job.getType()))
        .toList();
  }

  private JobWorker newWorker() {
    return new JobWorker(jobService, handlers, transactions, 20, Duration.ofMinutes(5));
  }
}
