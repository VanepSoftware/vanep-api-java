package br.com.vanep.servicerequest.seed;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contractreadiness.service.ContractReadinessService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.model.DependentSchoolDayModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.servicerequest.dto.ServiceRequestCreateRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDayRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestItemRequestDTO;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class ServiceRequestSeeder {

  private static final Logger log = LoggerFactory.getLogger(ServiceRequestSeeder.class);
  private static final String SEED_CLIENT_EMAIL = "ana.souza@seed.vanep.com.br";

  private final ServiceRequestService serviceRequestService;
  private final ServiceRequestRepository requests;
  private final UserRepository users;
  private final ClientRepository clients;
  private final DriverRepository drivers;
  private final ClientDriverRepository links;
  private final DependentRepository dependents;
  private final DependentSchoolDayRepository schoolDays;
  private final ContractReadinessService readiness;

  public ServiceRequestSeeder(
      ServiceRequestService serviceRequestService,
      ServiceRequestRepository requests,
      UserRepository users,
      ClientRepository clients,
      DriverRepository drivers,
      ClientDriverRepository links,
      DependentRepository dependents,
      DependentSchoolDayRepository schoolDays,
      ContractReadinessService readiness) {
    this.serviceRequestService = serviceRequestService;
    this.requests = requests;
    this.users = users;
    this.clients = clients;
    this.drivers = drivers;
    this.links = links;
    this.dependents = dependents;
    this.schoolDays = schoolDays;
    this.readiness = readiness;
  }

  @Transactional
  public void seed() {
    UserModel user = users.findByEmail(SEED_CLIENT_EMAIL).orElse(null);
    if (user == null) {
      return;
    }
    ClientModel client = clients.findByUserId(user.getId()).orElse(null);
    if (client == null) {
      return;
    }
    DependentModel dependent =
        dependents.findByClientId(client.getId()).stream()
            .min(Comparator.comparing(candidate -> candidate.getId()))
            .orElse(null);
    if (dependent == null) {
      log.info("Seed: service request skipped; no dependent.");
      return;
    }
    List<DependentSchoolDayModel> grid = schoolDays.findByDependentId(dependent.getId());
    if (!readiness.isReady(user, List.of(dependent), grid)) {
      log.info("Seed: service request skipped; the seed client or dependent is not ready.");
      return;
    }

    if (!hasAnyRequest(client)) {
      DriverModel driver = findDriverNotLinkedTo(client);
      if (driver == null) {
        log.info("Seed: service request skipped; no unlinked driver.");
        return;
      }
      serviceRequestService.send(user.getToken(), createRequest(driver, dependent, grid));
      log.info("Seed: open service request created for {}.", SEED_CLIENT_EMAIL);
    }

    if (!requests.existsByWithdrawalReasonIsNotNull()) {
      // Use the client's second dependent (Marina) so this seed never collides with the ACTIVE
      // contract seeded for the first dependent (Lucas) on an already-populated dev database.
      DependentModel retiredDependent =
          dependents.findByClientId(client.getId()).stream()
              .sorted(Comparator.comparing(candidate -> candidate.getId()))
              .skip(1)
              .findFirst()
              .orElse(null);
      DriverModel competingDriver = findDriverNotLinkedTo(client);
      if (retiredDependent != null && competingDriver != null) {
        List<DependentSchoolDayModel> retiredGrid =
            schoolDays.findByDependentId(retiredDependent.getId());
        if (readiness.isReady(user, List.of(retiredDependent), retiredGrid)) {
          String retiredToken =
              serviceRequestService
                  .send(
                      user.getToken(),
                      createRequest(competingDriver, retiredDependent, retiredGrid))
                  .token();
          requests
              .findByTokenAndClientId(retiredToken, client.getId())
              .ifPresent(
                  retired -> {
                    serviceRequestService.withdrawForCompetingContract(
                        retired.getId(),
                        retired.getToken(),
                        retired.getClientDriver().getId(),
                        competingDriver.getUser().getToken());
                    log.info(
                        "Seed: withdrawn competing service request created for {} <-> {}.",
                        SEED_CLIENT_EMAIL,
                        competingDriver.getUser().getEmail());
                  });
        }
      }
    }
  }

  boolean hasAnyRequest(ClientModel client) {
    return requests.countByClientIdAndStatusIn(
            client.getId(), EnumSet.allOf(ServiceRequestStatus.class))
        > 0;
  }

  @Nullable DriverModel findDriverNotLinkedTo(ClientModel client) {
    return drivers.findAll().stream()
        .filter(driver -> driver.getApprovalStatus() == DriverApprovalStatus.APPROVED)
        .filter(driver -> driver.isActive() && driver.isAvailable())
        .filter(driver -> links.findByPair(client.getId(), driver.getId()).isEmpty())
        .min(Comparator.comparing(driver -> driver.getId()))
        .orElse(null);
  }

  public ServiceRequestCreateRequestDTO createRequest(
      DriverModel driver, DependentModel dependent, List<DependentSchoolDayModel> grid) {
    return createRequest(driver, dependent, grid, LocalDate.now().plusMonths(1).withDayOfMonth(1));
  }

  public ServiceRequestCreateRequestDTO createRequest(
      DriverModel driver,
      DependentModel dependent,
      List<DependentSchoolDayModel> grid,
      LocalDate desiredStartDate) {
    List<ServiceRequestDayRequestDTO> roundTripOnSchoolDays =
        grid.stream()
            .map(day -> day.getWeekday())
            .sorted()
            .map(weekday -> new ServiceRequestDayRequestDTO(weekday, true, true))
            .toList();
    return new ServiceRequestCreateRequestDTO(
        driver.getToken(),
        desiredStartDate,
        "Portão azul, tocar o interfone.",
        List.of(new ServiceRequestItemRequestDTO(dependent.getToken(), roundTripOnSchoolDays)));
  }
}
