package br.com.vanep.seed;

import br.com.vanep.address.seed.PersonalAddressSeeder;
import br.com.vanep.auth.security.UserPasswordService;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.seed.ClientDriverSeeder;
import br.com.vanep.clientrating.seed.ClientRatingSeeder;
import br.com.vanep.contract.seed.ContractSeeder;
import br.com.vanep.dependent.seed.DependentSeeder;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.drivercnh.seed.DriverCnhSeeder;
import br.com.vanep.driverdocument.seed.DriverDocumentSeeder;
import br.com.vanep.driverrating.seed.DriverRatingSeeder;
import br.com.vanep.proposal.seed.ProposalSeeder;
import br.com.vanep.school.seed.SchoolSeeder;
import br.com.vanep.servicerequest.seed.ServiceRequestSeeder;
import br.com.vanep.trip.seed.TripSeeder;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import br.com.vanep.vehicle.seed.VehicleSeeder;
import br.com.vanep.vehicledocument.seed.VehicleDocumentSeeder;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class DataSeeder implements ApplicationRunner {
  private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);
  private static final int DEFAULT_SEED_WAIT_TOLERANCE_MINUTES = 5;

  private final UserRepository users;
  private final ClientRepository clients;
  private final DriverRepository drivers;
  private final SchoolSeeder schoolSeeder;
  private final PersonalAddressSeeder personalAddressSeeder;
  private final DependentSeeder dependentSeeder;
  private final DriverCnhSeeder driverCnhSeeder;
  private final DriverDocumentSeeder driverDocumentSeeder;
  private final DriverRatingSeeder driverRatingSeeder;
  private final ClientRatingSeeder clientRatingSeeder;
  private final TripSeeder tripSeeder;
  private final ClientDriverSeeder clientDriverSeeder;
  private final VehicleSeeder vehicleSeeder;
  private final VehicleDocumentSeeder vehicleDocumentSeeder;
  private final DriverUnderReviewSeeder driverUnderReviewSeeder;
  private final ContractSeeder contractSeeder;
  private final ServiceRequestSeeder serviceRequestSeeder;
  private final ProposalSeeder proposalSeeder;
  private final UserPasswordService userPasswords;

  @Value("${vanep.seed.enabled:false}")
  boolean enabled;

  @Value("${vanep.seed.only:false}")
  boolean seedOnly;

  @Value("${vanep.seed.admin.email:admin@vanep.com.br}")
  String adminEmail;

  @Value("${vanep.seed.admin.password:password}")
  String adminPassword;

  @Value("${vanep.seed.admin.document:56789012303}")
  String adminDocument;

  public DataSeeder(
      UserRepository users,
      ClientRepository clients,
      DriverRepository drivers,
      SchoolSeeder schoolSeeder,
      PersonalAddressSeeder personalAddressSeeder,
      DependentSeeder dependentSeeder,
      DriverCnhSeeder driverCnhSeeder,
      DriverDocumentSeeder driverDocumentSeeder,
      DriverRatingSeeder driverRatingSeeder,
      ClientRatingSeeder clientRatingSeeder,
      TripSeeder tripSeeder,
      ClientDriverSeeder clientDriverSeeder,
      VehicleSeeder vehicleSeeder,
      VehicleDocumentSeeder vehicleDocumentSeeder,
      DriverUnderReviewSeeder driverUnderReviewSeeder,
      ContractSeeder contractSeeder,
      ServiceRequestSeeder serviceRequestSeeder,
      ProposalSeeder proposalSeeder,
      UserPasswordService userPasswords) {
    this.users = users;
    this.clients = clients;
    this.drivers = drivers;
    this.schoolSeeder = schoolSeeder;
    this.personalAddressSeeder = personalAddressSeeder;
    this.dependentSeeder = dependentSeeder;
    this.driverCnhSeeder = driverCnhSeeder;
    this.driverDocumentSeeder = driverDocumentSeeder;
    this.driverRatingSeeder = driverRatingSeeder;
    this.clientRatingSeeder = clientRatingSeeder;
    this.tripSeeder = tripSeeder;
    this.clientDriverSeeder = clientDriverSeeder;
    this.vehicleSeeder = vehicleSeeder;
    this.vehicleDocumentSeeder = vehicleDocumentSeeder;
    this.driverUnderReviewSeeder = driverUnderReviewSeeder;
    this.contractSeeder = contractSeeder;
    this.serviceRequestSeeder = serviceRequestSeeder;
    this.proposalSeeder = proposalSeeder;
    this.userPasswords = userPasswords;
  }

  @Override
  public void run(ApplicationArguments args) {
    if (!enabled && !seedOnly) {
      return;
    }
    seedAdmin();
    seedClients();
    seedDrivers();
    schoolSeeder.seed();
    personalAddressSeeder.seed();
    dependentSeeder.seed();
    driverCnhSeeder.seed();
    driverDocumentSeeder.seed();
    vehicleSeeder.seed();
    vehicleDocumentSeeder.seed();
    driverUnderReviewSeeder.seed();
    clientDriverSeeder.seed();
    serviceRequestSeeder.seed();
    proposalSeeder.seed();
    contractSeeder.seed();
    proposalSeeder.seedAcceptedProposal();
    driverRatingSeeder.seed();
    clientRatingSeeder.seed();
    tripSeeder.seed();
    if (seedOnly) {
      log.info("Seed-only: data seeded; the application will shut down.");
    }
  }

  private void seedAdmin() {
    if (users.existsByEmail(adminEmail)) {
      log.info("Seed: admin user already exists ({}).", adminEmail);
      return;
    }
    UserModel admin = new UserModel();
    admin.setType(UserType.ADMIN);
    admin.setName("Vanep Admin");
    admin.setEmail(adminEmail);
    userPasswords.assignEncodedPassword(admin, adminPassword);
    admin.setDocument(adminDocument);
    admin.setVerified(true);
    users.save(admin);
    log.info("Seed: admin user created ({}).", adminEmail);
  }

  private void seedClients() {
    record ClientSeed(String name, String email, String document, @Nullable String phone) {}
    List<ClientSeed> seeds =
        List.of(
            new ClientSeed(
                "Ana Souza", "ana.souza@seed.vanep.com.br", "39053344705", "11987650001"),
            new ClientSeed("Bruno Lima", "bruno.lima@seed.vanep.com.br", "52998224725", null),
            new ClientSeed("Carla Nunes", "carla.nunes@seed.vanep.com.br", "11144477735", null),
            new ClientSeed("Diego Alves", "diego.alves@seed.vanep.com.br", "12345678909", null),
            new ClientSeed("Elena Rocha", "elena.rocha@seed.vanep.com.br", "86288366757", null),
            new ClientSeed(
                "Fernanda Dias", "fernanda.dias@seed.vanep.com.br", "74185296355", "61987650002"));

    for (ClientSeed seed : seeds) {
      if (users.existsByEmail(seed.email())) continue;
      UserModel user = new UserModel();
      user.setType(UserType.CLIENT);
      user.setName(seed.name());
      user.setEmail(seed.email());
      user.setDocument(seed.document());
      user.setPhone(seed.phone());
      userPasswords.assignEncodedPassword(user, "password");
      user.setVerified(true);
      user.setTermsAcceptedAt(Instant.now());
      users.save(user);
      ClientModel client = new ClientModel();
      client.setUser(user);
      clients.save(client);
      log.info("Seed: client created ({}).", seed.email());
    }
  }

  private void seedDrivers() {
    record DriverSeed(
        String name, String email, String document, String cnpj, DriverApprovalStatus status) {}
    List<DriverSeed> seeds =
        List.of(
            new DriverSeed(
                "Fabio Teixeira",
                "fabio.teixeira@seed.vanep.com.br",
                "23456789092",
                "11222333000181",
                DriverApprovalStatus.APPROVED),
            new DriverSeed(
                "Gustavo Santos",
                "gustavo.santos@seed.vanep.com.br",
                "34567890175",
                "22333444000192",
                DriverApprovalStatus.APPROVED),
            new DriverSeed(
                "Helena Costa",
                "helena.costa@seed.vanep.com.br",
                "45678901249",
                "33444555000103",
                DriverApprovalStatus.APPROVED),
            // Sent the onboarding and waits for the admin: pending files, a rejection and an
            // approval close to expiry, so the review queue has something to show.
            new DriverSeed(
                "Igor Prado",
                DriverUnderReviewSeeder.EMAIL,
                "67890123469",
                "44455566000183",
                DriverApprovalStatus.UNDER_REVIEW));

    for (DriverSeed seed : seeds) {
      var existingUser = users.findByEmail(seed.email());
      if (existingUser.isPresent()) {
        backfillWaitTolerance(existingUser.get());
        continue;
      }
      UserModel user = new UserModel();
      user.setType(UserType.DRIVER);
      user.setName(seed.name());
      user.setEmail(seed.email());
      user.setDocument(seed.document());
      userPasswords.assignEncodedPassword(user, "password");
      user.setVerified(true);
      user.setTermsAcceptedAt(Instant.now());
      users.save(user);
      DriverModel driver = new DriverModel();
      driver.setUser(user);
      driver.setDisplayName(seed.name());
      driver.setCnpj(seed.cnpj());
      driver.setApprovalStatus(seed.status());
      if (seed.status() == DriverApprovalStatus.UNDER_REVIEW) {
        driver.setSubmittedAt(Instant.now());
      }
      driver.setWaitToleranceMinutes(DEFAULT_SEED_WAIT_TOLERANCE_MINUTES);
      driver.setAvailable(true);
      drivers.save(driver);
      log.info("Seed: driver created ({}).", seed.email());
    }
  }

  // Databases seeded before drivers had a wait tolerance get it on the next start.
  private void backfillWaitTolerance(UserModel user) {
    drivers
        .findByUserId(user.getId())
        .filter(driver -> driver.getWaitToleranceMinutes() == null)
        .ifPresent(
            driver -> {
              driver.setWaitToleranceMinutes(DEFAULT_SEED_WAIT_TOLERANCE_MINUTES);
              drivers.save(driver);
              log.info("Seed: driver wait tolerance backfilled ({}).", user.getEmail());
            });
  }
}
