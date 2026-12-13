package br.com.vanep.dependentguardian;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependentguardian.enums.DependentGuardianStatus;
import br.com.vanep.dependentguardian.model.DependentGuardianModel;
import br.com.vanep.dependentguardian.repository.DependentGuardianRepository;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** Read access of a secondary guardian to a dependent shared by its owner. */
@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class DependentGuardianAccessTest {

  private static final String OWNER_EMAIL = "owner@vanep.com";
  private static final String GUARDIAN_EMAIL = "guardian@vanep.com";
  private static final String STRANGER_EMAIL = "stranger@vanep.com";

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private ClientRepository clients;
  @Autowired private DependentRepository dependents;
  @Autowired private DependentGuardianRepository guardians;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private MockMvc mockMvc;
  private ClientModel owner;
  private ClientModel guardian;
  private DependentModel lia;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    owner = createClient(OWNER_EMAIL, "Marta Souza", "10000000001");
    guardian = createClient(GUARDIAN_EMAIL, "Paulo Lima", "20000000002");
    createClient(STRANGER_EMAIL, "Estranho", "30000000003");
    lia = createDependent(owner, "Lia");
  }

  @Test
  void activeGuardianSeesTheDependentWithItsPermissions() throws Exception {
    share(lia, DependentGuardianStatus.ACTIVE, true, false, true);

    mockMvc
        .perform(get("/api/dependent/" + lia.getToken()).with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Lia"))
        .andExpect(jsonPath("$.guardianAccess.ownerName").value("Marta Souza"))
        .andExpect(jsonPath("$.guardianAccess.canEditSchoolDays").value(true))
        .andExpect(jsonPath("$.guardianAccess.canEditDetails").value(false))
        .andExpect(jsonPath("$.guardianAccess.canViewContract").value(true));
  }

  @Test
  void ownerSeesNoGuardianAccessBlock() throws Exception {
    share(lia, DependentGuardianStatus.ACTIVE, true, true, true);

    mockMvc
        .perform(get("/api/dependent/" + lia.getToken()).with(jwtFor(OWNER_EMAIL)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.guardianAccess").value(nullValue()));
  }

  @ParameterizedTest
  @EnumSource(
      value = DependentGuardianStatus.class,
      names = {"INVITED", "AWAITING_APPROVAL"})
  void guardianNotYetApprovedHasNoAccess(DependentGuardianStatus status) throws Exception {
    share(lia, status, true, true, true);

    mockMvc
        .perform(get("/api/dependent/" + lia.getToken()).with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("dependent.forbidden"));
    mockMvc
        .perform(get("/api/dependent/shared").with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").value(empty()));
  }

  @Test
  void anotherClientStillHasNoAccess() throws Exception {
    share(lia, DependentGuardianStatus.ACTIVE, true, true, true);

    mockMvc
        .perform(get("/api/dependent/" + lia.getToken()).with(jwtFor(STRANGER_EMAIL)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            get("/api/dependent/" + lia.getToken() + "/school-days").with(jwtFor(STRANGER_EMAIL)))
        .andExpect(status().isForbidden());
  }

  @Test
  void removedGuardianLosesAccess() throws Exception {
    DependentGuardianModel shared = share(lia, DependentGuardianStatus.ACTIVE, true, true, true);
    guardians.delete(shared);

    mockMvc
        .perform(get("/api/dependent/" + lia.getToken()).with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(status().isForbidden());
  }

  @Test
  void activeGuardianSeesTheSchoolDays() throws Exception {
    share(lia, DependentGuardianStatus.ACTIVE, false, false, false);

    mockMvc
        .perform(
            get("/api/dependent/" + lia.getToken() + "/school-days").with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").value(empty()));
  }

  @Test
  void guardianCannotWriteEvenWithEveryPermissionYet() throws Exception {
    share(lia, DependentGuardianStatus.ACTIVE, true, true, true);
    String path = "/api/dependent/" + lia.getToken();

    mockMvc
        .perform(
            patch(path)
                .with(jwtFor(GUARDIAN_EMAIL))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Outro\"}"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            put(path + "/school-days")
                .with(jwtFor(GUARDIAN_EMAIL))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"days\":[]}"))
        .andExpect(status().isForbidden());
    mockMvc.perform(delete(path).with(jwtFor(GUARDIAN_EMAIL))).andExpect(status().isForbidden());

    assertThat(dependents.findByToken(lia.getToken())).get().extracting("name").isEqualTo("Lia");
  }

  @Test
  void guardianCannotRestoreADependentTheOwnerDeleted() throws Exception {
    share(lia, DependentGuardianStatus.ACTIVE, true, true, true);
    mockMvc
        .perform(delete("/api/dependent/" + lia.getToken()).with(jwtFor(OWNER_EMAIL)))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(post("/api/dependent/" + lia.getToken() + "/restore").with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/dependent/" + lia.getToken()).with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/dependent/shared").with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(jsonPath("$").value(empty()));
  }

  @Test
  void sharedListHasOnlyActiveSharesOrderedByName() throws Exception {
    ClientModel otherOwner = createClient("other-owner@vanep.com", "Rita Alves", "40000000004");
    share(lia, DependentGuardianStatus.ACTIVE, false, true, false);
    share(createDependent(otherOwner, "Bruno"), DependentGuardianStatus.ACTIVE, true, false, false);
    share(
        createDependent(owner, "Caio"),
        DependentGuardianStatus.AWAITING_APPROVAL,
        true,
        true,
        true);

    mockMvc
        .perform(get("/api/dependent/shared").with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].name").value(contains("Bruno", "Lia")))
        .andExpect(
            jsonPath("$[*].guardianAccess.ownerName").value(contains("Rita Alves", "Marta Souza")))
        .andExpect(jsonPath("$[0].guardianAccess.canEditSchoolDays").value(true))
        .andExpect(jsonPath("$[1].guardianAccess.canEditDetails").value(true))
        .andExpect(jsonPath("$[0].client.token").value(otherOwner.getToken()));
  }

  @Test
  void sharedDependentsStayOutOfTheGuardiansOwnList() throws Exception {
    share(lia, DependentGuardianStatus.ACTIVE, true, true, true);
    createDependent(guardian, "Teo");

    mockMvc
        .perform(get("/api/dependent").with(jwtFor(GUARDIAN_EMAIL)))
        .andExpect(jsonPath("$[*].name").value(contains("Teo")));
    mockMvc
        .perform(get("/api/dependent/shared").with(jwtFor(OWNER_EMAIL)))
        .andExpect(jsonPath("$").value(empty()));
  }

  @Test
  void sharedListRunsTheSameQueriesForOneOrManyDependents() throws Exception {
    share(lia, DependentGuardianStatus.ACTIVE, true, true, true);
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    long one = counter.countStatements(this::getShared);

    for (int index = 0; index < 3; index++) {
      ClientModel anotherOwner =
          createClient("owner" + index + "@vanep.com", "Owner " + index, "5000000000" + index);
      share(
          createDependent(anotherOwner, "Kid " + index),
          DependentGuardianStatus.ACTIVE,
          true,
          true,
          true);
    }
    long many = counter.countStatements(this::getShared);

    assertThat(many).isEqualTo(one);
  }

  private void getShared() {
    try {
      mockMvc
          .perform(get("/api/dependent/shared").with(jwtFor(GUARDIAN_EMAIL)))
          .andExpect(status().isOk());
    } catch (Exception exception) {
      throw new IllegalStateException(exception);
    }
  }

  private DependentGuardianModel share(
      DependentModel dependent,
      DependentGuardianStatus status,
      boolean canEditSchoolDays,
      boolean canEditDetails,
      boolean canViewContract) {
    DependentGuardianModel shared = new DependentGuardianModel();
    shared.setDependentId(dependent.getId());
    shared.setClientId(guardian.getId());
    shared.setCode(UUID.randomUUID().toString().substring(0, 12));
    shared.setStatus(status);
    shared.setExpiresAt(Instant.now().plus(72, ChronoUnit.HOURS));
    shared.setCanEditSchoolDays(canEditSchoolDays);
    shared.setCanEditDetails(canEditDetails);
    shared.setCanViewContract(canViewContract);
    return guardians.save(shared);
  }

  private ClientModel createClient(String email, String name, String document) {
    UserModel user = new UserModel();
    user.setType(UserType.CLIENT);
    user.setName(name);
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    user = users.save(user);
    ClientModel client = new ClientModel();
    client.setUser(user);
    return clients.save(client);
  }

  private DependentModel createDependent(ClientModel client, String name) {
    DependentModel dependent = new DependentModel();
    dependent.setClientId(client.getId());
    dependent.setName(name);
    return dependents.save(dependent);
  }

  private static JwtRequestPostProcessor jwtFor(String email) {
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
