package br.com.vanep.schooltransportcredential.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driverdocument.enums.DriverDocumentType;
import br.com.vanep.schooltransportcredential.SchoolTransportCredentialFixtures;
import br.com.vanep.shared.document.enums.DocumentStatus;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicledocument.enums.VehicleDocumentType;
import br.com.vanep.vehicledocument.model.VehicleDocumentModel;
import br.com.vanep.vehicledocument.repository.VehicleDocumentRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractSchoolTransportCredentialControllerTest {

  @Autowired private WebApplicationContext webContext;
  @Autowired private ApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private ClientRepository clients;
  @Autowired private ClientDriverRepository links;
  @Autowired private ContractRepository contracts;
  @Autowired private VehicleDocumentRepository vehicleDocuments;

  private MockMvc mockMvc;
  private SchoolTransportCredentialFixtures fixtures;
  private DriverModel driver;
  private VehicleModel van;
  private String clientUid;
  private ContractModel contract;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(webContext).apply(springSecurity()).build();
    fixtures = new SchoolTransportCredentialFixtures(context);
    driver = fixtures.createDriver("motorista@vanep.com", "12345678909");
    van = fixtures.createVehicle(driver, "ABC1D23");
    ClientModel client = saveClient("cliente@vanep.com", "11144477735");
    clientUid = client.getUser().getToken();
    contract = saveContract(client, van);
  }

  private String path() {
    return "/api/contracts/" + contract.getToken() + "/school-transport-credentials";
  }

  @Test
  void theGuardianSeesEachCredentialOfTheDriverAndTheVanWithoutNumbers() throws Exception {
    fixtures.approveTheDriversDocuments(driver, "01234567890");
    fixtures.approveTheVansDocuments(van);

    mockMvc
        .perform(get(path()).with(clientJwt(clientUid)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.date").exists())
        .andExpect(jsonPath("$.driverRequirements.length()").value(3))
        .andExpect(jsonPath("$.driverRequirements[0].requirement").value("DRIVER_LICENSE"))
        .andExpect(jsonPath("$.driverRequirements[0].state").value("VALID"))
        .andExpect(jsonPath("$.driverRequirements[0].validUntil").doesNotExist())
        .andExpect(jsonPath("$.driverRequirements[1].requirement").value("SCHOOL_DRIVER_COURSE"))
        .andExpect(jsonPath("$.driverRequirements[2].requirement").value("CRIMINAL_RECORD"))
        .andExpect(jsonPath("$.vehicleRequirements.length()").value(3))
        .andExpect(jsonPath("$.vehicleRequirements[0].requirement").value("VEHICLE_REGISTRATION"))
        .andExpect(jsonPath("$.vehicleRequirements[0].state").value("VALID"))
        .andExpect(jsonPath("$.driverRequirements[0].number").doesNotExist())
        .andExpect(jsonPath("$.vehicleRequirements[2].number").doesNotExist())
        .andExpect(jsonPath("$.vehicleToken").doesNotExist());
  }

  @Test
  void anExpiredDocumentSaysSoWithoutTheDay() throws Exception {
    fixtures.approveTheDriversDocuments(driver, "01234567890");
    fixtures.approveTheVansDocuments(van);
    LocalDate expiredOn = LocalDate.now().minusDays(3);
    vehicleDocuments.findUnsupersededByVehicleIdIn(java.util.List.of(van.getId())).stream()
        .filter(document -> document.getDocumentType() == VehicleDocumentType.VEHICLE_INSPECTION)
        .forEach(document -> expire(document, expiredOn));

    mockMvc
        .perform(get(path()).with(clientJwt(clientUid)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.vehicleRequirements[1].requirement").value("VEHICLE_INSPECTION"))
        .andExpect(jsonPath("$.vehicleRequirements[1].state").value("EXPIRED"))
        .andExpect(jsonPath("$.vehicleRequirements[1].expiredOn").doesNotExist());
  }

  @Test
  void aDocumentInReviewOrRejectedIsJustNotProven() throws Exception {
    fixtures.createDriverDocument(
        driver, DriverDocumentType.SCHOOL_DRIVER_COURSE, "CURSO-1", DocumentStatus.PENDING);
    fixtures.createDriverDocument(
        driver, DriverDocumentType.CRIMINAL_RECORD, "CERT-1", DocumentStatus.REJECTED);

    mockMvc
        .perform(get(path()).with(clientJwt(clientUid)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverRequirements[0].state").value("MISSING"))
        .andExpect(jsonPath("$.driverRequirements[1].state").value("MISSING"))
        .andExpect(jsonPath("$.driverRequirements[2].state").value("MISSING"))
        .andExpect(jsonPath("$.vehicleRequirements[0].state").value("MISSING"));
  }

  @Test
  void theOptionalMunicipalAuthorizationShowsOnlyOnceApproved() throws Exception {
    mockMvc
        .perform(get(path()).with(clientJwt(clientUid)))
        .andExpect(jsonPath("$.driverRequirements.length()").value(3));

    fixtures.createDriverDocument(
        driver, DriverDocumentType.MUNICIPAL_AUTHORIZATION, "ALV-1", DocumentStatus.APPROVED);

    mockMvc
        .perform(get(path()).with(clientJwt(clientUid)))
        .andExpect(jsonPath("$.driverRequirements.length()").value(4))
        .andExpect(jsonPath("$.driverRequirements[3].requirement").value("MUNICIPAL_AUTHORIZATION"))
        .andExpect(jsonPath("$.driverRequirements[3].state").value("VALID"));
  }

  @Test
  void theDriverOfTheContractReadsItToo() throws Exception {
    mockMvc
        .perform(get(path()).with(clientJwt(driver.getUser().getToken())))
        .andExpect(status().isOk());
  }

  @Test
  void anotherGuardianIsRefused() throws Exception {
    String strangerUid = saveClient("outro@vanep.com", "39053344705").getUser().getToken();

    mockMvc.perform(get(path()).with(clientJwt(strangerUid))).andExpect(status().isForbidden());
  }

  @Test
  void withoutTokenIsUnauthorized() throws Exception {
    mockMvc.perform(get(path())).andExpect(status().isUnauthorized());
  }

  @Test
  void anUnknownContractIsRefused() throws Exception {
    mockMvc
        .perform(
            get("/api/contracts/nao-existe/school-transport-credentials")
                .with(clientJwt(clientUid)))
        .andExpect(status().isForbidden());
  }

  private void expire(VehicleDocumentModel document, LocalDate expiredOn) {
    document.setExpiresAt(expiredOn);
    vehicleDocuments.save(document);
  }

  private ClientModel saveClient(String email, String cpf) {
    UserModel user = new UserModel();
    user.setType(UserType.CLIENT);
    user.setName("Responsável");
    user.setEmail(email);
    user.setDocument(cpf);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    ClientModel client = new ClientModel();
    client.setUser(users.save(user));
    return clients.save(client);
  }

  private ContractModel saveContract(ClientModel client, VehicleModel vehicle) {
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    link.setStatus(RelationshipStatus.ACTIVE);
    ContractModel model = new ContractModel();
    model.setClientDriver(links.save(link));
    model.setVehicleId(vehicle.getId());
    model.setStatus(ContractStatus.ACTIVE);
    model.setStartsOn(LocalDate.now().minusMonths(1));
    model.setEndsOn(LocalDate.now().plusMonths(9));
    model.setTotalAmount(new BigDecimal("4200.00"));
    model.setInstallments(12);
    model.setDueDay(5);
    return contracts.save(model);
  }

  private static JwtRequestPostProcessor clientJwt(String uid) {
    return jwt()
        .jwt(token -> token.claim("uid", uid))
        .authorities(new SimpleGrantedAuthority("ROLE_CLIENT"));
  }
}
