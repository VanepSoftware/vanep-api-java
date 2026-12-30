package br.com.vanep.contract.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import br.com.vanep.contracttemplate.service.PublishedContractTemplates;
import br.com.vanep.country.model.CountryModel;
import br.com.vanep.country.repository.CountryRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.state.repository.StateRepository;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractControllerTest {

  @Autowired private WebApplicationContext context;
  @Autowired private ContractRepository contracts;
  @Autowired private VehicleRepository vehicles;
  @Autowired private ContractDocumentRepository documents;
  @Autowired private ContractTemplateRepository templates;
  @Autowired private ScheduleService schedules;
  @Autowired private TransactionTemplate transactions;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private ClientDriverRepository links;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private UserRepository users;
  @Autowired private DependentRepository dependents;
  @Autowired private AddressRepository addresses;
  @Autowired private SchoolRepository schools;
  @Autowired private CityRepository cities;
  @Autowired private StateRepository states;
  @Autowired private CountryRepository countries;

  private static final String CLIENT_PHONE = "19999990000";
  private static final Instant T0 = Instant.parse("2030-06-15T12:00:00Z");

  private MockMvc mockMvc;
  private int sequence;
  private CityModel city;
  private SchoolModel school;
  private AddressModel address;
  private ClientDriverModel link;
  private DependentModel lucas;
  private String mariaUid;
  private String carlosUid;
  private String strangerUid;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

    city = createCity();
    ClientModel maria = createClient("maria@vanep.com", "11144477735");
    DriverModel carlos = createDriver("carlos@vanep.com", "52998224725");
    mariaUid = maria.getUser().getToken();
    carlosUid = carlos.getUser().getToken();
    strangerUid = createClient("bruno@vanep.com", "12345678909").getUser().getToken();

    link = createLink(maria, carlos);
    school = createSchool(city);
    address = createAddress(city);
    lucas = createDependent(maria, school, address);
  }

  @Test
  void rejectsUnauthenticated() throws Exception {
    mockMvc.perform(get("/api/contracts")).andExpect(status().isUnauthorized());
    mockMvc.perform(get("/api/contracts/anything")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get("/api/client-drivers/" + link.getToken() + "/contracts"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void directCreationIsNotAllowed() throws Exception {
    mockMvc
        .perform(
            post("/api/contracts")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(jsonPath("$.code").value("request.method_not_allowed"));

    assertThat(contracts.count()).isZero();
  }

  @Test
  void bothPartiesReadTheContract() throws Exception {
    String token = createContract();

    mockMvc
        .perform(get("/api/contracts/" + token).with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(token));
    mockMvc
        .perform(get("/api/contracts/" + token).with(partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(token));
  }

  @Test
  void returnsSchoolAddressDependentAgePickupStateUfAndLiveWaitToleranceAcrossContractRoutes()
      throws Exception {
    AddressModel schoolAddress = new AddressModel();
    schoolAddress.setCity(city);
    schoolAddress.setZipCode("13073000");
    schoolAddress.setStreet("Avenida Brasil");
    schoolAddress.setNumber("500");
    schoolAddress.setNeighborhood("Guanabara");
    schoolAddress = addresses.save(schoolAddress);
    school.setAddressId(schoolAddress.getId());
    schools.save(school);

    lucas.setBirthDate(LocalDate.now(TripService.SERVICE_ZONE).minusYears(9));
    dependents.save(lucas);

    DriverModel driver = link.getDriver();
    driver.setWaitToleranceMinutes(null);
    drivers.save(driver);

    String token = createContract();

    mockMvc
        .perform(get("/api/contracts/" + token).with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(nullValue()))
        .andExpect(jsonPath("$.items[0].dependentAge").value(9))
        .andExpect(jsonPath("$.items[0].pickupStateUf").value("SP"))
        .andExpect(jsonPath("$.items[0].schoolAddress.street").value("Avenida Brasil"))
        .andExpect(jsonPath("$.items[0].schoolAddress.number").value("500"));

    driver.setWaitToleranceMinutes(10);
    drivers.save(driver);

    for (JwtRequestPostProcessor caller :
        List.of(partyJwt(mariaUid, "CLIENT"), partyJwt(carlosUid, "DRIVER"), adminJwt())) {
      mockMvc
          .perform(get("/api/contracts/" + token).with(caller))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(10))
          .andExpect(jsonPath("$.items[0].dependentAge").value(9))
          .andExpect(jsonPath("$.items[0].pickupStateUf").value("SP"))
          .andExpect(jsonPath("$.items[0].schoolAddress.street").value("Avenida Brasil"));
    }

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].driverWaitToleranceMinutes").value(10))
        .andExpect(jsonPath("$.content[0].items[0].dependentAge").value(9))
        .andExpect(jsonPath("$.content[0].items[0].pickupStateUf").value("SP"))
        .andExpect(jsonPath("$.content[0].items[0].schoolAddress.street").value("Avenida Brasil"));

    mockMvc
        .perform(linkContracts().with(partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].driverWaitToleranceMinutes").value(10))
        .andExpect(jsonPath("$[0].items[0].dependentAge").value(9))
        .andExpect(jsonPath("$[0].items[0].pickupStateUf").value("SP"))
        .andExpect(jsonPath("$[0].items[0].schoolAddress.street").value("Avenida Brasil"));

    mockMvc
        .perform(patchContract(token, "{\"status\":\"SUSPENDED\"}", adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(10))
        .andExpect(jsonPath("$.items[0].dependentAge").value(9))
        .andExpect(jsonPath("$.items[0].pickupStateUf").value("SP"))
        .andExpect(jsonPath("$.items[0].schoolAddress.street").value("Avenida Brasil"));

    mockMvc
        .perform(delete("/api/contracts/" + token).with(adminJwt()))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(post("/api/contracts/" + token + "/restore").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(10))
        .andExpect(jsonPath("$.items[0].dependentAge").value(9))
        .andExpect(jsonPath("$.items[0].pickupStateUf").value("SP"))
        .andExpect(jsonPath("$.items[0].schoolAddress.street").value("Avenida Brasil"));
  }

  @Test
  void anotherClientCannotReadTheContract() throws Exception {
    String token = createContract();

    mockMvc
        .perform(get("/api/contracts/" + token).with(partyJwt(strangerUid, "CLIENT")))
        .andExpect(status().isForbidden());
  }

  @Test
  void bothPartiesListTheContractsOfTheirLink() throws Exception {
    String token = createContract();

    mockMvc
        .perform(linkContracts().with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].token").value(token));
    mockMvc
        .perform(linkContracts().with(partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1));
  }

  @Test
  void theFamilySeesTheVanOfTheContractWithItsPlate() throws Exception {
    ContractModel contract = contracts.findByToken(createContract()).orElseThrow();
    VehicleModel van = saveVehicle(link.getDriver());
    jdbc.update("update contract set vehicle_id = ? where id = ?", van.getId(), contract.getId());

    mockMvc
        .perform(linkContracts().with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].vehicleToken").value(van.getToken()))
        .andExpect(jsonPath("$[0].vehicle.plate").value("SDF4E21"))
        .andExpect(jsonPath("$[0].vehicle.model").value("Sprinter 415"))
        .andExpect(jsonPath("$[0].vehicle.manufactureYear").value(2020))
        .andExpect(jsonPath("$[0].vehicle.color").value("Branca"))
        .andExpect(jsonPath("$[0].vehicle.photoFront").value(nullValue()))
        .andExpect(jsonPath("$[0].closedAt").value(nullValue()));
  }

  @ParameterizedTest
  @EnumSource(
      value = ContractStatus.class,
      names = {"AWAITING_SIGNATURES", "CANCELLED"})
  void withoutBothSignaturesTheVanAndThePhoneAreHiddenFromTheOtherParty(ContractStatus status)
      throws Exception {
    ContractModel contract = saveContractWithVanAndPhone(status);

    for (String route : List.of("$[0]", "$")) {
      MockHttpServletRequestBuilder request =
          route.equals("$") ? get("/api/contracts/" + contract.getToken()) : linkContracts();
      mockMvc
          .perform(request.with(partyJwt(mariaUid, "CLIENT")))
          .andExpect(status().isOk())
          .andExpect(jsonPath(route + ".vehicle").value(nullValue()))
          .andExpect(jsonPath(route + ".vehicleToken").value(nullValue()))
          .andExpect(jsonPath(route + ".clientPhone").value(nullValue()));
      mockMvc
          .perform(request.with(partyJwt(carlosUid, "DRIVER")))
          .andExpect(status().isOk())
          .andExpect(jsonPath(route + ".vehicle.plate").value("SDF4E21"))
          .andExpect(jsonPath(route + ".vehicleToken").isNotEmpty())
          .andExpect(jsonPath(route + ".clientPhone").value(nullValue()));
    }
    mockMvc
        .perform(get("/api/contracts/" + contract.getToken()).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.vehicle.plate").value("SDF4E21"))
        .andExpect(jsonPath("$.clientPhone").value(CLIENT_PHONE));
    mockMvc
        .perform(get("/api/contracts").with(listOnlyAdminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].vehicle.plate").value("SDF4E21"))
        .andExpect(jsonPath("$.content[0].clientPhone").value(CLIENT_PHONE));
  }

  @Test
  void afterBothSignaturesTheClientSeesTheVanAndTheDriverSeesThePhone() throws Exception {
    ContractModel contract = saveContractWithVanAndPhone(ContractStatus.SIGNED);

    mockMvc
        .perform(get("/api/contracts/" + contract.getToken()).with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.vehicle.plate").value("SDF4E21"))
        .andExpect(jsonPath("$.vehicleToken").isNotEmpty())
        .andExpect(jsonPath("$.clientPhone").value(nullValue()));
    mockMvc
        .perform(get("/api/contracts/" + contract.getToken()).with(partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.vehicle.plate").value("SDF4E21"))
        .andExpect(jsonPath("$.clientPhone").value(CLIENT_PHONE));
  }

  @Test
  void anotherClientCannotListTheContractsOfTheLink() throws Exception {
    createContract();

    mockMvc
        .perform(linkContracts().with(partyJwt(strangerUid, "CLIENT")))
        .andExpect(status().isForbidden());
  }

  @Test
  void neitherPartyCanPatchTheContract() throws Exception {
    String token = createContract();

    mockMvc
        .perform(patchContract(token, "{\"status\":\"ENDED\"}", partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(patchContract(token, "{\"status\":\"ENDED\"}", partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isForbidden());

    assertThat(contracts.findByToken(token).orElseThrow().getStatus())
        .isEqualTo(ContractStatus.ACTIVE);
  }

  @Test
  void adminEndsAnActiveContract() throws Exception {
    String token = createContract();

    mockMvc
        .perform(patchContract(token, "{\"status\":\"ENDED\"}", adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ENDED"));
  }

  @Test
  void clearingTheStatusIsRefused() throws Exception {
    String token = createContract();

    mockMvc
        .perform(patchContract(token, "{\"status\":null}", adminJwt()))
        .andExpect(status().isBadRequest());
  }

  @Test
  void anEmptyPatchLeavesEveryStoredFieldUnchanged() throws Exception {
    String token = createContract();
    ContractModel before = contracts.findByToken(token).orElseThrow();

    mockMvc
        .perform(patchContract(token, "{}", adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));

    ContractModel after = contracts.findByToken(token).orElseThrow();
    assertThat(after.getStatus()).isEqualTo(before.getStatus());
    assertThat(after.getStartsOn()).isEqualTo(before.getStartsOn());
    assertThat(after.getEndsOn()).isEqualTo(before.getEndsOn());
    assertThat(after.getTotalAmount()).isEqualByComparingTo(before.getTotalAmount());
    assertThat(after.getInstallments()).isEqualTo(before.getInstallments());
    assertThat(after.getDueDay()).isEqualTo(before.getDueDay());
    assertThat(after.getClientDriver().getToken()).isEqualTo(link.getToken());
    assertThat(after.getUpdatedAt()).isEqualTo(before.getUpdatedAt());
  }

  @Test
  void adminDeletesTheContractAndItLeavesTheListing() throws Exception {
    String token = createContract();

    mockMvc
        .perform(delete("/api/contracts/" + token).with(adminJwt()))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0));
  }

  @Test
  void adminRestoresADeletedContract() throws Exception {
    String token = createContract();
    mockMvc
        .perform(delete("/api/contracts/" + token).with(adminJwt()))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(post("/api/contracts/" + token + "/restore").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(token))
        .andExpect(jsonPath("$.items.length()").value(1));

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()))
        .andExpect(jsonPath("$.content.length()").value(1));
  }

  @Test
  void responsesExposeTokensAndNoNumericIdentifier() throws Exception {
    String token = createContract();

    String single =
        mockMvc
            .perform(get("/api/contracts/" + token).with(partyJwt(mariaUid, "CLIENT")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.token").value(token))
            .andExpect(jsonPath("$.clientDriverToken").value(link.getToken()))
            .andExpect(jsonPath("$.items[0].token").isNotEmpty())
            .andExpect(jsonPath("$.items[0].dependentToken").value(lucas.getToken()))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String listing =
        mockMvc
            .perform(get("/api/contracts").with(adminJwt()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(List.of(single, listing))
        .allSatisfy(body -> assertThat(body).doesNotContainPattern("\"(id|[A-Za-z]+Id)\"\\s*:"));
  }

  @Test
  void listingAndDetailExposeSituationActivityTimestampAndShowContractDiagnosticFields()
      throws Exception {
    ContractTemplateModel template = templates.save(PublishedContractTemplates.contractV1());
    Instant later = Instant.parse("2030-06-15T14:30:00Z");
    Instant deliveryFailedAt = Instant.parse("2030-06-15T14:25:00Z");
    Instant documentMissingAt = Instant.parse("2030-06-15T14:30:00Z");

    String token =
        transactions.execute(
            status -> {
              ContractModel contract = new ContractModel();
              contract.setClientDriver(link);
              contract.setStatus(ContractStatus.AWAITING_SIGNATURES);
              contract.setStartsOn(LocalDate.of(2027, 2, 1));
              contract.setEndsOn(LocalDate.of(2027, 12, 15));
              contract.setTotalAmount(new BigDecimal("4200.00"));
              contract.setInstallments(12);
              contract.setDueDay(5);
              ContractModel saved = contracts.save(contract);

              ContractDocumentModel doc = new ContractDocumentModel();
              doc.setContractId(saved.getId());
              doc.setTemplate(template);
              doc.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
              doc.setStatus(ContractDocumentStatus.READY);
              doc.setRenderJobToken("render-job-1");
              doc.setSignatureSendJobToken("send-job-1");
              doc.setSignatureSentAt(Instant.parse("2030-06-15T14:00:00Z"));
              doc.setSignatureDeliveryFailedAt(deliveryFailedAt);
              doc.setFailedAt(Instant.parse("2030-06-15T13:50:00Z"));
              doc.setFailureCode(ContractDocumentFailureCode.RENDER_FAILED);
              ContractDocumentModel savedDoc = documents.save(doc);
              documents.markDocumentMissing(savedDoc.getId(), later);
              return saved.getToken();
            });

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].situation").value("AWAITING_CLIENT"))
        .andExpect(jsonPath("$.content[0].updatedAt").value(later.toString()))
        .andExpect(jsonPath("$.content[0].document.failureCode").value("RENDER_FAILED"))
        .andExpect(jsonPath("$.content[0].signature.sendRequested").value(true))
        .andExpect(
            jsonPath("$.content[0].signature.deliveryFailedAt").value(deliveryFailedAt.toString()))
        .andExpect(
            jsonPath("$.content[0].signature.documentMissingAt")
                .value(documentMissingAt.toString()));

    JwtRequestPostProcessor listOnlyAdmin =
        jwt()
            .jwt(t -> t.claim("roles", List.of("ROLE_ADMIN")).subject("lister@vanep.com"))
            .authorities(
                new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority("list_contracts"));

    mockMvc
        .perform(get("/api/contracts").with(listOnlyAdmin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].situation").value("AWAITING_CLIENT"))
        .andExpect(jsonPath("$.content[0].updatedAt").value(later.toString()))
        .andExpect(jsonPath("$.content[0].document.failedAt").doesNotExist())
        .andExpect(jsonPath("$.content[0].document.failureCode").doesNotExist())
        .andExpect(jsonPath("$.content[0].signature.sendRequested").value(true))
        .andExpect(jsonPath("$.content[0].signature.deliveryFailedAt").doesNotExist())
        .andExpect(jsonPath("$.content[0].signature.documentMissingAt").doesNotExist());

    mockMvc
        .perform(get("/api/contracts/" + token).with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.situation").value("AWAITING_CLIENT"))
        .andExpect(jsonPath("$.updatedAt").value(later.toString()))
        .andExpect(jsonPath("$.document.failedAt").doesNotExist())
        .andExpect(jsonPath("$.document.failureCode").doesNotExist())
        .andExpect(jsonPath("$.signature.sendRequested").value(true))
        .andExpect(jsonPath("$.signature.deliveryFailedAt").doesNotExist())
        .andExpect(jsonPath("$.signature.documentMissingAt").doesNotExist());
  }

  @Test
  void listFiltersByRepeatedSituationAndCountsTheWholeMatch() throws Exception {
    ContractModel active = saveContract(link, ContractStatus.ACTIVE);
    ContractModel signed = saveContract(link, ContractStatus.SIGNED);
    saveContract(link, ContractStatus.ENDED);
    ContractModel awaitingClient = saveAwaitingContract(link, document -> sent(document));
    saveAwaitingContract(link, document -> {});

    mockMvc
        .perform(
            get("/api/contracts")
                .with(adminJwt())
                .param("situation", "ACTIVE", "SIGNED", "AWAITING_CLIENT")
                .param("size", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content.length()").value(2));

    mockMvc
        .perform(
            get("/api/contracts")
                .with(adminJwt())
                .param("situation", "ACTIVE", "SIGNED", "AWAITING_CLIENT")
                .param("sort", "updatedAt,asc"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[*].token")
                .value(
                    containsInAnyOrder(
                        active.getToken(), signed.getToken(), awaitingClient.getToken())))
        .andExpect(
            jsonPath("$.content[*].situation")
                .value(containsInAnyOrder("ACTIVE", "SIGNED", "AWAITING_CLIENT")));
  }

  @Test
  void needsActionListsTheOldestStuckContractFirstWithTheExactTotal() throws Exception {
    ContractModel documentFailed =
        saveAwaitingContract(link, document -> document.setStatus(ContractDocumentStatus.FAILED));
    ContractModel sendFailed =
        saveAwaitingContract(link, document -> document.setSignatureSendFailedAt(T0));
    ContractModel missingDocument =
        saveAwaitingContract(
            link,
            document -> {
              sent(document);
              document.setSignatureDocumentMissingAt(T0);
            });
    saveAwaitingContract(link, document -> sent(document));
    saveContract(link, ContractStatus.ACTIVE);
    setUpdatedAt(documentFailed, T0.plusSeconds(30));
    setUpdatedAt(sendFailed, T0.plusSeconds(10));
    setUpdatedAt(missingDocument, T0.plusSeconds(20));

    mockMvc
        .perform(
            get("/api/contracts")
                .with(adminJwt())
                .param("needsAction", "true")
                .param("size", "1")
                .param("sort", "updatedAt,asc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].token").value(sendFailed.getToken()))
        .andExpect(jsonPath("$.content[0].situation").value("SEND_FAILED"));

    mockMvc
        .perform(
            get("/api/contracts")
                .with(adminJwt())
                .param("needsAction", "true")
                .param("size", "1")
                .param("page", "2")
                .param("sort", "updatedAt,asc"))
        .andExpect(jsonPath("$.content[0].token").value(documentFailed.getToken()))
        .andExpect(jsonPath("$.totalElements").value(3));
  }

  @Test
  void needsActionIsJoinedWithSituationByOr() throws Exception {
    ContractModel sendFailed =
        saveAwaitingContract(link, document -> document.setSignatureSendFailedAt(T0));
    ContractModel active = saveContract(link, ContractStatus.ACTIVE);
    saveContract(link, ContractStatus.ENDED);

    mockMvc
        .perform(
            get("/api/contracts")
                .with(adminJwt())
                .param("needsAction", "true")
                .param("situation", "ACTIVE"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(
            jsonPath("$.content[*].token")
                .value(containsInAnyOrder(sendFailed.getToken(), active.getToken())));

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("needsAction", "false"))
        .andExpect(jsonPath("$.totalElements").value(3));
  }

  @Test
  void aSearchLongerThanTheLimitIsRejected() throws Exception {
    mockMvc
        .perform(
            get("/api/contracts")
                .with(adminJwt())
                .param("q", "a".repeat(ContractController.SEARCH_MAX_LENGTH + 1)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("request.parameter_invalid"));
    mockMvc
        .perform(
            get("/api/contracts")
                .with(adminJwt())
                .param("q", "a".repeat(ContractController.SEARCH_MAX_LENGTH)))
        .andExpect(status().isOk());
  }

  @Test
  void qMatchesNamesIgnoringCaseAndAccentsAndTheTokenPrefix() throws Exception {
    ClientDriverModel joaoLink =
        createLink(
            createClient("João Silva", "joao@vanep.com", "98765432100"),
            createDriver("carlos2@vanep.com", "11122233344"));
    ContractModel joaoContract = saveContract(joaoLink, ContractStatus.ACTIVE);
    saveContract(link, ContractStatus.ACTIVE);

    for (String term : List.of("joao", "JOÃO SIL", "ilva")) {
      mockMvc
          .perform(get("/api/contracts").with(adminJwt()).param("q", term))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalElements").value(1))
          .andExpect(jsonPath("$.content[0].token").value(joaoContract.getToken()));
    }

    mockMvc
        .perform(
            get("/api/contracts")
                .with(adminJwt())
                .param("q", joaoContract.getToken().substring(0, 8)))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].token").value(joaoContract.getToken()));

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("q", "   "))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  void driverKeepsOnlyTheContractsOfThatDriverToken() throws Exception {
    DriverModel other = createDriver("other-driver@vanep.com", "22233344455");
    ClientDriverModel otherLink =
        createLink(createClient("Outra Cliente", "other@vanep.com", "33344455566"), other);
    ContractModel otherContract = saveContract(otherLink, ContractStatus.ACTIVE);
    saveContract(link, ContractStatus.ACTIVE);

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("driver", other.getToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].token").value(otherContract.getToken()))
        .andExpect(jsonPath("$.content[0].driverToken").value(other.getToken()));
  }

  @Test
  void updatedFromKeepsTheContractsWithActivityAtOrAfterTheInstant() throws Exception {
    setUpdatedAt(saveContract(link, ContractStatus.ACTIVE), T0.minusSeconds(60));
    ContractModel documentMoved = saveAwaitingContract(link, document -> sent(document));
    setUpdatedAt(documentMoved, T0.minusSeconds(60));
    setDocumentUpdatedAt(documentMoved, T0.plusSeconds(60));
    ContractModel recent = saveContract(link, ContractStatus.SIGNED);
    setUpdatedAt(recent, T0);

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("updatedFrom", T0.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(
            jsonPath("$.content[*].token")
                .value(containsInAnyOrder(documentMoved.getToken(), recent.getToken())));

    mockMvc
        .perform(
            get("/api/contracts")
                .with(adminJwt())
                .param("updatedFrom", T0.toString().replace("Z", ".000Z")))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  void sortsByTheLastActivityInEitherDirectionAndNewestFirstByDefault() throws Exception {
    ContractModel oldest = saveContract(link, ContractStatus.ACTIVE);
    setUpdatedAt(oldest, T0);
    ContractModel middle = saveContract(link, ContractStatus.SIGNED);
    setUpdatedAt(middle, T0.plusSeconds(10));
    ContractModel newest = saveAwaitingContract(link, document -> sent(document));
    setUpdatedAt(newest, T0.minusSeconds(100));
    setDocumentUpdatedAt(newest, T0.plusSeconds(20));

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("sort", "updatedAt,asc"))
        .andExpect(
            jsonPath("$.content[*].token")
                .value(contains(oldest.getToken(), middle.getToken(), newest.getToken())));

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("sort", "updatedAt,desc"))
        .andExpect(
            jsonPath("$.content[*].token")
                .value(contains(newest.getToken(), middle.getToken(), oldest.getToken())));

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()))
        .andExpect(jsonPath("$.content[0].token").value(newest.getToken()));
  }

  @Test
  void documentStatusStillFiltersTheListing() throws Exception {
    saveContract(link, ContractStatus.ACTIVE);
    ContractModel failed =
        saveAwaitingContract(link, document -> document.setStatus(ContractDocumentStatus.FAILED));

    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("documentStatus", "FAILED"))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].token").value(failed.getToken()));
  }

  @Test
  void invalidFilterValuesAreRefusedWithAnErrorCode() throws Exception {
    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("situation", "NOT_A_SITUATION"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("request.parameter_invalid"));
    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("needsAction", "maybe"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("request.parameter_invalid"));
    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("updatedFrom", "yesterday"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("request.parameter_invalid"));
    mockMvc
        .perform(get("/api/contracts").with(adminJwt()).param("sort", "createdAt,desc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("contract.sort.invalid"));
  }

  @Test
  void aCallerWithoutListContractsCannotFilterTheListing() throws Exception {
    mockMvc
        .perform(get("/api/contracts").with(partyJwt(mariaUid, "CLIENT")).param("q", "maria"))
        .andExpect(status().isForbidden());
  }

  @Test
  void myContractsRequireAuthentication() throws Exception {
    mockMvc.perform(get("/api/contracts/me?group=PENDING")).andExpect(status().isUnauthorized());
    mockMvc.perform(get("/api/contracts/me/counts")).andExpect(status().isUnauthorized());
  }

  @Test
  void aClientListsItsContractsWithTheDependentNamesAndNoSignatureWithoutDocument()
      throws Exception {
    String token = createContract();

    mockMvc
        .perform(
            get("/api/contracts/me").param("group", "ACTIVE").with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].token").value(token))
        .andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
        .andExpect(jsonPath("$.content[0].clientName").value("Cliente"))
        .andExpect(jsonPath("$.content[0].driverName").value("Motorista"))
        .andExpect(jsonPath("$.content[0].dependentNames[0]").value("Lucas"))
        .andExpect(jsonPath("$.content[0].startsOn").value("2027-02-01"))
        .andExpect(jsonPath("$.content[0].endsOn").value("2027-12-15"))
        .andExpect(jsonPath("$.content[0].signature").doesNotExist())
        .andExpect(jsonPath("$.content[0].closedAt").doesNotExist());
  }

  @Test
  void aDriverListsTheContractsOfItsLinksAndAStrangerSeesNone() throws Exception {
    createContract();

    mockMvc
        .perform(
            get("/api/contracts/me").param("group", "ACTIVE").with(partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1));
    mockMvc
        .perform(
            get("/api/contracts/me").param("group", "ACTIVE").with(partyJwt(strangerUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
  }

  @Test
  void aPendingContractShowsItsSignatureAndAClosedOneWhenItClosed() throws Exception {
    ContractModel pending = saveAwaitingContract(link, ContractControllerTest::sent);
    ClientModel ana = createClient("Ana Costa", "ana@vanep.com", "98765432100");
    ContractModel cancelled =
        saveAwaitingContract(createLink(ana, link.getDriver()), ContractControllerTest::sent);
    jdbc.update(
        "update contract set status = 'CANCELLED', closed_at = ? where id = ?",
        OffsetDateTime.ofInstant(T0.plusSeconds(60), ZoneOffset.UTC),
        cancelled.getId());

    mockMvc
        .perform(
            get("/api/contracts/me").param("group", "PENDING").with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].token").value(pending.getToken()))
        .andExpect(jsonPath("$.content[0].signature.status").value("AWAITING_CLIENT"))
        .andExpect(jsonPath("$.content[0].signature.deadlineAt").isNotEmpty())
        .andExpect(jsonPath("$.content[0].signature.cancelReason").doesNotExist())
        .andExpect(jsonPath("$.content[0].closedAt").doesNotExist());
    mockMvc
        .perform(
            get("/api/contracts/me")
                .param("group", "CLOSED")
                .with(partyJwt(ana.getUser().getToken(), "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].token").value(cancelled.getToken()))
        .andExpect(jsonPath("$.content[0].signature.status").value("CANCELLED"))
        .andExpect(jsonPath("$.content[0].closedAt").value("2030-06-15T12:01:00Z"));
  }

  @Test
  void aSearchLongerThanTheLimitIsRejectedInMyContracts() throws Exception {
    mockMvc
        .perform(
            get("/api/contracts/me")
                .param("group", "ACTIVE")
                .param("q", "a".repeat(ContractController.SEARCH_MAX_LENGTH + 1))
                .with(partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("request.parameter_invalid"));
    mockMvc
        .perform(
            get("/api/contracts/me")
                .param("group", "ACTIVE")
                .param("q", "a".repeat(ContractController.SEARCH_MAX_LENGTH))
                .with(partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isOk());
  }

  @Test
  void theSearchTextFiltersByTheNameOfTheOtherPartyIgnoringAccents() throws Exception {
    ClientModel joao = createClient("João Pedro", "joao@vanep.com", "98765432100");
    ContractModel byName = saveContract(createLink(joao, link.getDriver()), ContractStatus.ACTIVE);
    saveContract(link, ContractStatus.SUSPENDED);

    mockMvc
        .perform(
            get("/api/contracts/me")
                .param("group", "ACTIVE")
                .param("q", "JOAO")
                .with(partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].token").value(byName.getToken()));
  }

  @Test
  void theSearchTextAlsoFiltersByTheNameOfAStudent() throws Exception {
    String token = createContract();
    saveContract(link, ContractStatus.SUSPENDED);

    for (JwtRequestPostProcessor caller :
        List.of(partyJwt(carlosUid, "DRIVER"), partyJwt(mariaUid, "CLIENT"))) {
      mockMvc
          .perform(
              get("/api/contracts/me").param("group", "ACTIVE").param("q", "LUCAS").with(caller))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalElements").value(1))
          .andExpect(jsonPath("$.content[0].token").value(token));
    }
  }

  @Test
  void aSortInTheRequestDoesNotChangeTheFixedOrderOfTheGroup() throws Exception {
    ClientModel zelia = createClient("Zélia", "zelia@vanep.com", "98765432100");
    ClientModel agata = createClient("Ágata", "agata@vanep.com", "11122233396");
    ContractModel last = saveContract(createLink(zelia, link.getDriver()), ContractStatus.ACTIVE);
    ContractModel first = saveContract(createLink(agata, link.getDriver()), ContractStatus.SIGNED);

    mockMvc
        .perform(
            get("/api/contracts/me")
                .param("group", "ACTIVE")
                .param("sort", "startsOn,desc")
                .with(partyJwt(carlosUid, "DRIVER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].token").value(first.getToken()))
        .andExpect(jsonPath("$.content[1].token").value(last.getToken()));
  }

  @Test
  void myContractsArePaged() throws Exception {
    saveContract(link, ContractStatus.ENDED);
    saveContract(link, ContractStatus.TERMINATED);
    saveContract(link, ContractStatus.CANCELLED);

    mockMvc
        .perform(
            get("/api/contracts/me")
                .param("group", "CLOSED")
                .param("page", "1")
                .param("size", "2")
                .with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content.length()").value(1));
  }

  @Test
  void assistantsAndAdminsCannotListContractsOfTheirOwn() throws Exception {
    createContract();
    String assistantUid =
        createUser(UserType.ASSISTANT, "Auxiliar", "assistant@vanep.com", "98765432100").getToken();
    String adminUid =
        createUser(UserType.ADMIN, "Admin", "admin@vanep.com", "11122233396").getToken();

    for (JwtRequestPostProcessor caller :
        List.of(partyJwt(assistantUid, "ASSISTANT"), partyJwt(adminUid, "ADMIN"))) {
      mockMvc
          .perform(get("/api/contracts/me").param("group", "PENDING").with(caller))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("contract.me.not_party_role"));
      mockMvc
          .perform(get("/api/contracts/me/counts").with(caller))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("contract.me.not_party_role"));
    }
  }

  @Test
  void aMissingOrUnknownGroupIsABadRequest() throws Exception {
    mockMvc
        .perform(get("/api/contracts/me").with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            get("/api/contracts/me").param("group", "INVALID").with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            get("/api/contracts/me")
                .param("group", "SUPERSEDED")
                .with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isBadRequest());
  }

  @Test
  void theCountsLeaveTheSupersededAndRemovedContractsOut() throws Exception {
    saveContract(link, ContractStatus.AWAITING_SIGNATURES);
    saveContract(link, ContractStatus.ACTIVE);
    saveContract(link, ContractStatus.CANCELLED);
    saveContract(link, ContractStatus.SUPERSEDED);
    ContractModel removed = saveContract(link, ContractStatus.ENDED);
    contracts.delete(removed);

    mockMvc
        .perform(get("/api/contracts/me/counts").with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pending").value(1))
        .andExpect(jsonPath("$.active").value(1))
        .andExpect(jsonPath("$.closed").value(1));
    mockMvc
        .perform(get("/api/contracts/me/counts").with(partyJwt(strangerUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pending").value(0))
        .andExpect(jsonPath("$.active").value(0))
        .andExpect(jsonPath("$.closed").value(0));
  }

  @Test
  void theMyContractsRoutesWinOverTheTokenRoute() throws Exception {
    createContract();

    mockMvc
        .perform(
            get("/api/contracts/me").param("group", "ACTIVE").with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.code").doesNotExist());
    mockMvc
        .perform(get("/api/contracts/me/counts").with(partyJwt(mariaUid, "CLIENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.active").value(1));
  }

  private String createContract() {
    return transactions.execute(
        status -> {
          ContractModel contract = new ContractModel();
          contract.setClientDriver(link);
          contract.setStatus(ContractStatus.ACTIVE);
          contract.setStartsOn(LocalDate.of(2027, 2, 1));
          contract.setEndsOn(LocalDate.of(2027, 12, 15));
          contract.setTotalAmount(new BigDecimal("4200.00"));
          contract.setInstallments(12);
          contract.setDueDay(5);

          ContractItemModel item = new ContractItemModel();
          item.setDependentId(lucas.getId());
          item.setSchoolId(school.getId());
          item.setPickupCityId(city.getId());
          item.setPickupZipCode(address.getZipCode());
          item.setPickupStreet(address.getStreet());
          item.setPickupNumber(address.getNumber());
          item.setSnapshot(
              new ContractItemModel.Snapshot(
                  ContractItemModel.Snapshot.CURRENT_VERSION,
                  new ContractItemModel.Snapshot.Dependent(lucas.getName(), lucas.getBirthDate()),
                  new ContractItemModel.Snapshot.School(school.getName()),
                  new ContractItemModel.Snapshot.Pickup(city.getName(), city.getState().getUf())));
          item.setSchedule(
              schedules.create(
                  List.of(
                      new ScheduleSlotRequestDTO(
                          DayOfWeek.MONDAY,
                          RouteLeg.OUTBOUND,
                          OperationShift.MORNING,
                          LocalTime.of(6, 40)))));
          contract.addItem(item);

          ContractModel saved = contracts.save(contract);
          links.updateStatusUnlessBlocked(link.getId(), RelationshipStatus.ACTIVE.name());
          return saved.getToken();
        });
  }

  private ContractModel saveContract(ClientDriverModel contractLink, ContractStatus status) {
    ContractModel contract = new ContractModel();
    contract.setClientDriver(contractLink);
    contract.setStatus(status);
    contract.setStartsOn(LocalDate.of(2027, 2, 1).plusDays(sequence++));
    contract.setEndsOn(LocalDate.of(2027, 12, 15));
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(12);
    contract.setDueDay(5);
    return contracts.save(contract);
  }

  private ContractModel saveAwaitingContract(
      ClientDriverModel contractLink, Consumer<ContractDocumentModel> documentCustomizer) {
    ContractModel contract = saveContract(contractLink, ContractStatus.AWAITING_SIGNATURES);
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(contract.getId());
    document.setTemplate(findOrSaveTemplate());
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setStatus(ContractDocumentStatus.READY);
    document.setRenderJobToken("job-" + sequence++);
    documentCustomizer.accept(document);
    documents.save(document);
    return contract;
  }

  private ContractTemplateModel findOrSaveTemplate() {
    return templates.findAll().stream()
        .findFirst()
        .orElseGet(() -> templates.save(PublishedContractTemplates.contractV1()));
  }

  private static void sent(ContractDocumentModel document) {
    document.setSignatureSentAt(T0);
  }

  private void setUpdatedAt(ContractModel contract, Instant updatedAt) {
    jdbc.update(
        "update contract set updated_at = ? where id = ?",
        OffsetDateTime.ofInstant(updatedAt, ZoneOffset.UTC),
        contract.getId());
  }

  private VehicleModel saveVehicle(DriverModel owner) {
    VehicleModel vehicle = new VehicleModel();
    vehicle.setDriver(owner);
    vehicle.setPlate("SDF4E21");
    vehicle.setBrand("Mercedes-Benz");
    vehicle.setModel("Sprinter 415");
    vehicle.setManufactureYear(2020);
    vehicle.setColor("Branca");
    vehicle.setCapacity(15);
    return vehicles.save(vehicle);
  }

  private void setDocumentUpdatedAt(ContractModel contract, Instant updatedAt) {
    jdbc.update(
        "update contract_document set updated_at = ? where contract_id = ?",
        OffsetDateTime.ofInstant(updatedAt, ZoneOffset.UTC),
        contract.getId());
  }

  private MockHttpServletRequestBuilder patchContract(
      String token, String body, JwtRequestPostProcessor caller) {
    return patch("/api/contracts/" + token)
        .with(caller)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private MockHttpServletRequestBuilder linkContracts() {
    return get("/api/client-drivers/" + link.getToken() + "/contracts");
  }

  private ClientDriverModel createLink(ClientModel client, DriverModel driver) {
    ClientDriverModel model = new ClientDriverModel();
    model.setClient(client);
    model.setDriver(driver);
    model.setOrigin(LinkOrigin.CLIENT_SEARCH);
    model.setStatus(RelationshipStatus.PENDING);
    return links.save(model);
  }

  private DependentModel createDependent(
      ClientModel client, SchoolModel school, AddressModel address) {
    DependentModel dependent = new DependentModel();
    dependent.setClientId(client.getId());
    dependent.setName("Lucas");
    dependent.setSchoolId(school.getId());
    dependent.setAddressId(address.getId());
    return dependents.save(dependent);
  }

  private AddressModel createAddress(CityModel city) {
    AddressModel address = new AddressModel();
    address.setCity(city);
    address.setZipCode("13015904");
    address.setStreet("Rua A");
    address.setNumber("10");
    return addresses.save(address);
  }

  private SchoolModel createSchool(CityModel city) {
    SchoolModel school = new SchoolModel();
    school.setName("Escola Municipal");
    school.setCity(city);
    return schools.save(school);
  }

  private CityModel createCity() {
    CountryModel country = new CountryModel();
    country.setName("Brasil");
    country.setIsoCode("BR");
    country.setPhoneCode("+55");
    country.setCurrency("BRL");
    country.setLocale("pt-BR");
    country = countries.save(country);

    StateModel state = new StateModel();
    state.setName("São Paulo");
    state.setUf("SP");
    state.setCountry(country);
    state = states.save(state);

    CityModel city = new CityModel();
    city.setState(state);
    city.setName("Campinas");
    return cities.save(city);
  }

  private ClientModel createClient(String email, String document) {
    return createClient("Cliente", email, document);
  }

  private ClientModel createClient(String name, String email, String document) {
    ClientModel client = new ClientModel();
    client.setUser(createUser(UserType.CLIENT, name, email, document));
    return clients.save(client);
  }

  private DriverModel createDriver(String email, String document) {
    DriverModel driver = new DriverModel();
    driver.setUser(createUser(UserType.DRIVER, "Motorista", email, document));
    driver.setDisplayName(driver.getUser().getName());
    driver.setApprovalStatus(DriverApprovalStatus.APPROVED);
    return drivers.save(driver);
  }

  private UserModel createUser(UserType type, String name, String email, String document) {
    UserModel user = new UserModel();
    user.setType(type);
    user.setName(name);
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    return users.save(user);
  }

  private ContractModel saveContractWithVanAndPhone(ContractStatus status) {
    ContractModel contract = saveContract(link, status);
    VehicleModel van = saveVehicle(link.getDriver());
    jdbc.update("update contract set vehicle_id = ? where id = ?", van.getId(), contract.getId());
    jdbc.update("update users set phone = ? where token = ?", CLIENT_PHONE, mariaUid);
    return contract;
  }

  private JwtRequestPostProcessor listOnlyAdminJwt() {
    return jwt()
        .authorities(
            new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("list_contracts"));
  }

  private JwtRequestPostProcessor adminJwt() {
    return jwt()
        .jwt(token -> token.claim("roles", List.of("ROLE_ADMIN")).subject("admin@vanep.com"))
        .authorities(
            new SimpleGrantedAuthority("ROLE_ADMIN"),
            new SimpleGrantedAuthority("list_contracts"),
            new SimpleGrantedAuthority("show_contract"),
            new SimpleGrantedAuthority("update_contract"),
            new SimpleGrantedAuthority("delete_contract"),
            new SimpleGrantedAuthority("restore_contract"));
  }

  private JwtRequestPostProcessor partyJwt(String uid, String role) {
    return jwt()
        .jwt(token -> token.claim("uid", uid).claim("roles", List.of("ROLE_" + role)).subject(uid))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }
}
