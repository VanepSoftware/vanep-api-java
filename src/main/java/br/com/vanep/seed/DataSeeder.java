package br.com.vanep.seed;

import br.com.vanep.address.seed.PersonalAddressSeeder;
import br.com.vanep.auth.security.PermissionEnum;
import br.com.vanep.auth.security.PermissionRegistry;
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
import br.com.vanep.role.RoleName;
import br.com.vanep.role.model.RoleModel;
import br.com.vanep.role.repository.RoleRepository;
import br.com.vanep.rolepermission.model.RolePermissionModel;
import br.com.vanep.rolepermission.repository.RolePermissionRepository;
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
import java.util.Set;
import java.util.stream.Stream;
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
  private static final String ADMIN_BUNDLE_NAME = "ADMIN";
  private static final String CLIENT_BUNDLE_NAME = "CLIENT";
  private static final String ASSISTANT_BUNDLE_NAME = "ASSISTANT";
  private static final String DRIVER_BUNDLE_NAME = "DRIVER";
  private static final int DEFAULT_SEED_WAIT_TOLERANCE_MINUTES = 5;

  private final UserRepository users;
  private final ClientRepository clients;
  private final DriverRepository drivers;
  private final RoleRepository roles;
  private final RolePermissionRepository rolePermissions;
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
      RoleRepository roles,
      RolePermissionRepository rolePermissions,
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
    this.roles = roles;
    this.rolePermissions = rolePermissions;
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
    seedRoles();
    seedAdminPermissions();
    seedClientPermissions();
    seedAssistantPermissions();
    seedDriverPermissions();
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

  private void seedRoles() {
    record RoleSeed(String name, String description, RoleName roleName) {}
    List<RoleSeed> seeds =
        List.of(
            new RoleSeed("admin", "Full system access", RoleName.ADMIN),
            new RoleSeed("client", "Standard client access", RoleName.CLIENT),
            new RoleSeed("driver", "Driver access", RoleName.DRIVER),
            new RoleSeed("assistant", "Assistant access", RoleName.ASSISTANT));

    for (RoleSeed seed : seeds) {
      if (roles.findByRoleName(seed.roleName()).isPresent()) continue;
      RoleModel role = roles.findByName(seed.name()).orElseGet(RoleModel::new);
      role.setName(seed.name());
      role.setDescription(seed.description());
      role.setRoleName(seed.roleName());
      roles.save(role);
      log.info("Seed: role tagged with role_name ({}).", seed.roleName());
    }
  }

  private void seedAdminPermissions() {
    RoleModel adminRole =
        roles
            .findByRoleName(RoleName.ADMIN)
            .orElseThrow(() -> new IllegalStateException("Seed: ADMIN role not found."));
    RolePermissionModel bundle = adminRole.getRolePermission();
    Set<String> allPermissions = PermissionRegistry.all();
    boolean alreadyComplete =
        bundle != null && Set.copyOf(bundle.getPermissions()).equals(allPermissions);
    if (!alreadyComplete) {
      if (bundle == null) {
        bundle = new RolePermissionModel();
        bundle.setName(ADMIN_BUNDLE_NAME);
      }
      bundle.setPermissions(List.copyOf(allPermissions));
      bundle = rolePermissions.save(bundle);
      adminRole.setRolePermission(bundle);
      roles.save(adminRole);
      log.info("Seed: ADMIN bundle synced with all permissions.");
    }
    backfillAdminRoleId(adminRole);
  }

  private void seedClientPermissions() {
    RoleModel clientRole =
        roles
            .findByRoleName(RoleName.CLIENT)
            .orElseThrow(() -> new IllegalStateException("Seed: CLIENT role not found."));
    if (clientRole.getRolePermission() == null) {
      RolePermissionModel bundle = new RolePermissionModel();
      bundle.setName(CLIENT_BUNDLE_NAME);
      bundle.setPermissions(clientPermissions());
      bundle = rolePermissions.save(bundle);
      clientRole.setRolePermission(bundle);
      roles.save(clientRole);
      log.info(
          "Seed: CLIENT bundle created with dependents, driver rating and conversation"
              + " permissions.");
    }
  }

  static List<String> clientPermissions() {
    return Stream.concat(
            PermissionEnum.crudFor("dependents").stream(),
            Stream.of(
                PermissionEnum.CREATE_DRIVER_RATING.value(),
                PermissionEnum.LIST_CLIENT_CONVERSATIONS.value()))
        .toList();
  }

  private void seedAssistantPermissions() {
    RoleModel assistantRole =
        roles
            .findByRoleName(RoleName.ASSISTANT)
            .orElseThrow(() -> new IllegalStateException("Seed: ASSISTANT role not found."));
    if (assistantRole.getRolePermission() == null) {
      RolePermissionModel bundle = new RolePermissionModel();
      bundle.setName(ASSISTANT_BUNDLE_NAME);
      bundle.setPermissions(
          List.of(
              PermissionEnum.SHOW_ASSISTANT.value(),
              PermissionEnum.UPDATE_ASSISTANT.value(),
              PermissionEnum.REVOKE_ASSISTANT.value()));
      bundle = rolePermissions.save(bundle);
      assistantRole.setRolePermission(bundle);
      roles.save(assistantRole);
      log.info("Seed: ASSISTANT bundle created with profile permissions.");
    }
  }

  private void seedDriverPermissions() {
    RoleModel driverRole =
        roles
            .findByRoleName(RoleName.DRIVER)
            .orElseThrow(() -> new IllegalStateException("Seed: DRIVER role not found."));
    if (driverRole.getRolePermission() == null) {
      RolePermissionModel bundle = new RolePermissionModel();
      bundle.setName(DRIVER_BUNDLE_NAME);
      bundle.setPermissions(
          List.of(
              PermissionEnum.LIST_ASSISTANTS.value(),
              PermissionEnum.PAUSE_ASSISTANT.value(),
              PermissionEnum.RESUME_ASSISTANT.value(),
              PermissionEnum.REVOKE_ASSISTANT.value(),
              PermissionEnum.CREATE_ASSISTANT_INVITE.value(),
              PermissionEnum.CANCEL_ASSISTANT_INVITE.value(),
              PermissionEnum.CREATE_DRIVER_CNH.value(),
              PermissionEnum.LIST_DRIVER_CNHS.value(),
              PermissionEnum.CREATE_DRIVER_DOCUMENT.value(),
              PermissionEnum.LIST_DRIVER_DOCUMENTS.value(),
              PermissionEnum.START_TRIP.value(),
              PermissionEnum.FINISH_TRIP.value(),
              PermissionEnum.CREATE_CLIENT_RATING.value(),
              PermissionEnum.LIST_CLIENT_RATINGS.value(),
              PermissionEnum.SHOW_CLIENT_RATING.value(),
              PermissionEnum.LIST_DRIVER_CONVERSATIONS.value()));
      bundle = rolePermissions.save(bundle);
      driverRole.setRolePermission(bundle);
      roles.save(driverRole);
      log.info("Seed: DRIVER bundle created with assistant, CNH, Document and Trip permissions.");
    }
  }

  private void backfillAdminRoleId(RoleModel adminRole) {
    users
        .findByTypeAndRoleIdIsNull(UserType.ADMIN)
        .forEach(
            admin -> {
              admin.setRoleId(adminRole.getId());
              users.save(admin);
              log.info("Seed: role_id of admin {} updated.", admin.getEmail());
            });
  }

  private void seedAdmin() {
    if (users.existsByEmail(adminEmail)) {
      log.info("Seed: admin user already exists ({}).", adminEmail);
      return;
    }
    RoleModel adminRole = roles.findByRoleName(RoleName.ADMIN).orElseThrow();
    UserModel admin = new UserModel();
    admin.setType(UserType.ADMIN);
    admin.setRoleId(adminRole.getId());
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

    RoleModel clientRole = roles.findByRoleName(RoleName.CLIENT).orElseThrow();
    for (ClientSeed seed : seeds) {
      if (users.existsByEmail(seed.email())) continue;
      UserModel user = new UserModel();
      user.setType(UserType.CLIENT);
      user.setRoleId(clientRole.getId());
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

    RoleModel driverRole = roles.findByRoleName(RoleName.DRIVER).orElseThrow();
    for (DriverSeed seed : seeds) {
      var existingUser = users.findByEmail(seed.email());
      if (existingUser.isPresent()) {
        backfillWaitTolerance(existingUser.get());
        continue;
      }
      UserModel user = new UserModel();
      user.setType(UserType.DRIVER);
      user.setRoleId(driverRole.getId());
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
