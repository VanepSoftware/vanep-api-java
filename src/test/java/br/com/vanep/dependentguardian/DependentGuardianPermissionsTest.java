package br.com.vanep.dependentguardian;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.city.model.CityModel;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.dependentguardian.enums.DependentGuardianStatus;
import br.com.vanep.dependentguardian.model.DependentGuardianModel;
import br.com.vanep.dependentguardian.repository.DependentGuardianRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.familyinvite.StudentFamilyFixtures;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

/** What an approved secondary guardian may do, as the owner allowed, and what the driver sees. */
@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class DependentGuardianPermissionsTest {

  private static final String OWNER = "marta@vanep.com";
  private static final String GUARDIAN = "paulo@vanep.com";
  private static final String STRANGER = "estranho@vanep.com";
  private static final String ONE_MONDAY =
      "{\"days\":[{\"weekday\":\"MONDAY\",\"schoolShift\":\"MORNING\"}]}";

  @Autowired private WebApplicationContext context;
  @Autowired private StudentFamilyFixtures fixtures;
  @Autowired private UserRepository users;
  @Autowired private DependentRepository dependents;
  @Autowired private DependentSchoolDayRepository schoolDays;
  @Autowired private DependentGuardianRepository guardians;
  @Autowired private ClientDriverRepository links;
  @Autowired private ContractRepository contracts;
  @Autowired private ContractService contractService;
  @Autowired private ScheduleService schedules;
  @Autowired private TransactionTemplate transactions;

  private MockMvc mockMvc;
  private CityModel city;
  private SchoolModel school;
  private ClientModel marta;
  private ClientModel paulo;
  private DriverModel carlos;
  private DependentModel lia;
  private String liaPath;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    city = fixtures.createCity();
    school = fixtures.createSchool(city, "Colégio Horizonte");
    marta = fixtures.createClient("Marta Souza", OWNER, "12345678909");
    paulo = fixtures.createClient("Paulo Lima", GUARDIAN, "11144477735");
    fixtures.createClient("Estranho", STRANGER, "39053344705");
    carlos = fixtures.createDriver("Carlos Pereira", "carlos@vanep.com", "52998224725");
    lia = fixtures.createDependent(marta, "Lia Souza", school, city, null);
    liaPath = "/api/dependent/" + lia.getToken();
  }

  // Details and address

  @Test
  void withoutTheDetailsPermissionTheGuardianCannotEdit() throws Exception {
    share(DependentGuardianStatus.ACTIVE, true, false, true);

    patchAs(GUARDIAN, liaPath, "{\"name\":\"Outro\"}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("dependent_guardian.permission.denied"));

    assertThat(dependents.findByToken(lia.getToken()))
        .get()
        .extracting("name")
        .isEqualTo("Lia Souza");
  }

  @Test
  void withTheDetailsPermissionTheGuardianEditsDetailsAndAddress() throws Exception {
    share(DependentGuardianStatus.ACTIVE, false, true, false);

    patchAs(
            GUARDIAN,
            liaPath,
            "{\"name\":\"Lia S. Lima\",\"phone\":\"11988887777\",\"address\":{\"cityToken\":\""
                + city.getToken()
                + "\",\"street\":\"Rua Nova\",\"zipCode\":\"13015905\",\"number\":\"42\"}}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Lia S. Lima"))
        .andExpect(jsonPath("$.address.street").value("Rua Nova"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"document\":\"52998224725\"}", "{\"isSelf\":true}"})
  void onlyTheOwnerChangesWhoTheChildIs(String body) throws Exception {
    share(DependentGuardianStatus.ACTIVE, true, true, true);

    patchAs(GUARDIAN, liaPath, body)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("dependent_guardian.owner_only_field"));
    patchAs(OWNER, liaPath, body).andExpect(status().isOk());
  }

  // School days

  @Test
  void schoolDaysFollowTheirOwnPermission() throws Exception {
    share(DependentGuardianStatus.ACTIVE, false, true, true);

    putAs(GUARDIAN, liaPath + "/school-days", ONE_MONDAY)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("dependent_guardian.permission.denied"));
    assertThat(schoolDays.findByDependentId(lia.getId())).isEmpty();
  }

  @Test
  void withTheSchoolDaysPermissionTheGuardianReplacesThem() throws Exception {
    share(DependentGuardianStatus.ACTIVE, true, false, false);

    putAs(GUARDIAN, liaPath + "/school-days", ONE_MONDAY)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].weekday").value(contains("MONDAY")));
    // The details permission is a separate switch.
    patchAs(GUARDIAN, liaPath, "{\"name\":\"Outro\"}").andExpect(status().isForbidden());
  }

  @Test
  void aRevokedPermissionStopsTheNextRequest() throws Exception {
    share(DependentGuardianStatus.ACTIVE, true, true, true);
    putAs(GUARDIAN, liaPath + "/school-days", ONE_MONDAY).andExpect(status().isOk());

    putAs(
            OWNER,
            liaPath + "/guardian/permissions",
            "{\"canEditSchoolDays\":false,\"canEditDetails\":true,\"canViewContract\":true}")
        .andExpect(status().isOk());

    putAs(GUARDIAN, liaPath + "/school-days", "{\"days\":[]}").andExpect(status().isForbidden());
    assertThat(schoolDays.findByDependentId(lia.getId())).hasSize(1);
  }

  // Limits that no permission lifts

  @Test
  void aGuardianNotYetApprovedCannotWrite() throws Exception {
    share(DependentGuardianStatus.AWAITING_APPROVAL, true, true, true);

    patchAs(GUARDIAN, liaPath, "{\"name\":\"Outro\"}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("dependent.forbidden"));
    putAs(GUARDIAN, liaPath + "/school-days", ONE_MONDAY).andExpect(status().isForbidden());
  }

  @Test
  void deletingStaysWithTheOwnerWhateverThePermissions() throws Exception {
    share(DependentGuardianStatus.ACTIVE, true, true, true);

    mockMvc.perform(delete(liaPath).with(as(GUARDIAN))).andExpect(status().isForbidden());
    assertThat(dependents.findByToken(lia.getToken())).isPresent();
  }

  @Test
  void anOpenContractLocksSchoolAndAddressForTheGuardianToo() throws Exception {
    share(DependentGuardianStatus.ACTIVE, true, true, true);
    createActiveContract(lia);

    putAs(GUARDIAN, liaPath + "/school-days", ONE_MONDAY)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("dependent.open_contract"));
    patchAs(GUARDIAN, liaPath, "{\"schoolToken\":null}")
        .andExpect(status().isUnprocessableContent());
    // A detail the contract did not copy still changes.
    patchAs(GUARDIAN, liaPath, "{\"name\":\"Lia S. Lima\"}").andExpect(status().isOk());
  }

  @Test
  void aStrangerStillCannotWrite() throws Exception {
    share(DependentGuardianStatus.ACTIVE, true, true, true);

    patchAs(STRANGER, liaPath, "{\"name\":\"Outro\"}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("dependent.forbidden"));
    putAs(STRANGER, liaPath + "/school-days", ONE_MONDAY).andExpect(status().isForbidden());
  }

  // Contract, read-only

  @Test
  void theGuardianSeesOnlyTheirChildsPartOfTheContract() throws Exception {
    DependentModel sibling = fixtures.createDependent(marta, "Teo Souza", school, city, null);
    share(DependentGuardianStatus.ACTIVE, false, false, true);
    createActiveContract(lia, sibling);

    mockMvc
        .perform(get(liaPath + "/contract").with(as(GUARDIAN)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.driverName").value("Carlos Pereira"))
        .andExpect(jsonPath("$.item.dependentToken").value(lia.getToken()))
        .andExpect(jsonPath("$.item.dependentName").value("Lia Souza"))
        .andExpect(jsonPath("$.item.slots[0].weekday").value("MONDAY"))
        .andExpect(jsonPath("$.totalAmount").doesNotExist())
        .andExpect(jsonPath("$.clientName").doesNotExist())
        .andExpect(jsonPath("$.document").doesNotExist());
  }

  @Test
  void withoutTheContractPermissionTheGuardianSeesNothing() throws Exception {
    share(DependentGuardianStatus.ACTIVE, true, true, false);
    createActiveContract(lia);

    mockMvc
        .perform(get(liaPath + "/contract").with(as(GUARDIAN)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("dependent_guardian.permission.denied"));
    mockMvc
        .perform(get(liaPath + "/contract").with(as(STRANGER)))
        .andExpect(status().isForbidden());
  }

  @Test
  void aChildWithoutAContractInForceAnswersNotFound() throws Exception {
    share(DependentGuardianStatus.ACTIVE, false, false, true);

    mockMvc
        .perform(get(liaPath + "/contract").with(as(GUARDIAN)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("dependent.contract.not_found"));
    mockMvc.perform(get(liaPath + "/contract").with(as(OWNER))).andExpect(status().isNotFound());
  }

  @Test
  void theOwnerReadsTheSameSummary() throws Exception {
    createActiveContract(lia);

    mockMvc
        .perform(get(liaPath + "/contract").with(as(OWNER)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.item.dependentToken").value(lia.getToken()));
  }

  // The driver

  @Test
  void theDriverSeesTheOwnerAndTheApprovedGuardian() throws Exception {
    setPhone(marta, "11911111111");
    setPhone(paulo, "11922222222");
    share(DependentGuardianStatus.ACTIVE, false, false, false);
    createActiveContract(lia);

    mockMvc
        .perform(get("/api/drivers/me/students").with(asDriver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].guardians[*].name").value(contains("Marta Souza", "Paulo Lima")))
        .andExpect(
            jsonPath("$[0].guardians[*].phone").value(contains("11911111111", "11922222222")))
        .andExpect(jsonPath("$[0].guardians[*].primary").value(contains(true, false)));
  }

  @Test
  void aGuardianNotYetApprovedIsNotShownToTheDriver() throws Exception {
    share(DependentGuardianStatus.AWAITING_APPROVAL, true, true, true);
    createActiveContract(lia);

    mockMvc
        .perform(get("/api/drivers/me/students").with(asDriver()))
        .andExpect(jsonPath("$[0].guardians[*].name").value(contains("Marta Souza")));
  }

  @Test
  void aGuardianWhoLeftIsNoLongerShownToTheDriver() throws Exception {
    share(DependentGuardianStatus.ACTIVE, true, true, true);
    createActiveContract(lia);
    mockMvc
        .perform(delete("/api/clients/me/shared-dependents/" + lia.getToken()).with(as(GUARDIAN)))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(get("/api/drivers/me/students").with(asDriver()))
        .andExpect(jsonPath("$[0].guardians[*].name").value(contains("Marta Souza")));
  }

  private void share(
      DependentGuardianStatus status,
      boolean canEditSchoolDays,
      boolean canEditDetails,
      boolean canViewContract) {
    DependentGuardianModel shared = new DependentGuardianModel();
    shared.setDependentId(lia.getId());
    shared.setClientId(paulo.getId());
    shared.setCode(UUID.randomUUID().toString().substring(0, 12));
    shared.setStatus(status);
    shared.setExpiresAt(Instant.now().plus(72, ChronoUnit.HOURS));
    shared.setCanEditSchoolDays(canEditSchoolDays);
    shared.setCanEditDetails(canEditDetails);
    shared.setCanViewContract(canViewContract);
    guardians.save(shared);
  }

  private void setPhone(ClientModel client, String phone) {
    var user = users.findById(client.getUser().getId()).orElseThrow();
    user.setPhone(phone);
    users.save(user);
  }

  private void createActiveContract(DependentModel... children) {
    String contractToken =
        transactions.execute(
            status -> {
              ClientDriverModel link = new ClientDriverModel();
              link.setClient(marta);
              link.setDriver(carlos);
              link.setOrigin(LinkOrigin.CLIENT_SEARCH);
              link.setStatus(RelationshipStatus.PENDING);
              ContractModel contract = new ContractModel();
              contract.setClientDriver(links.save(link));
              contract.setStatus(ContractStatus.SIGNED);
              contract.setStartsOn(LocalDate.now().minusMonths(1));
              contract.setEndsOn(LocalDate.now().plusMonths(6));
              contract.setTotalAmount(new BigDecimal("4200.00"));
              contract.setInstallments(12);
              contract.setDueDay(5);
              for (DependentModel child : children) {
                contract.addItem(itemFor(child));
              }
              return contracts.save(contract).getToken();
            });
    contractService.update(
        contractToken, new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.ACTIVE)));
  }

  private ContractItemModel itemFor(DependentModel child) {
    ContractItemModel item = new ContractItemModel();
    item.setDependentId(child.getId());
    item.setSchoolId(school.getId());
    item.setPickupCityId(city.getId());
    item.setPickupZipCode("01001000");
    item.setPickupStreet("Rua A");
    item.setPickupNumber("10");
    item.setSnapshot(
        new ContractItemModel.Snapshot(
            ContractItemModel.Snapshot.CURRENT_VERSION,
            new ContractItemModel.Snapshot.Dependent(child.getName(), child.getBirthDate()),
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
    return item;
  }

  private ResultActions patchAs(String email, String path, String body) throws Exception {
    return mockMvc.perform(
        patch(path).with(as(email)).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private ResultActions putAs(String email, String path, String body) throws Exception {
    return mockMvc.perform(
        put(path).with(as(email)).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private JwtRequestPostProcessor asDriver() {
    String uid = carlos.getUser().getToken();
    return jwt().jwt(token -> token.claim("uid", uid).subject(uid));
  }

  private static JwtRequestPostProcessor as(String email) {
    return jwt()
        .jwt(token -> token.subject(email).claim("roles", List.of("ROLE_CLIENT")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_CLIENT"),
            new SimpleGrantedAuthority("list_dependents"),
            new SimpleGrantedAuthority("show_dependent"),
            new SimpleGrantedAuthority("update_dependent"),
            new SimpleGrantedAuthority("delete_dependent"));
  }
}
