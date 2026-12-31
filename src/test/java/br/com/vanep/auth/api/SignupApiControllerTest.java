package br.com.vanep.auth.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.auth.dto.ClientSignupRequestDTO;
import br.com.vanep.auth.enums.AuthCodePurpose;
import br.com.vanep.auth.mail.MailService;
import br.com.vanep.auth.signup.PasswordSignupService;
import br.com.vanep.auth.signup.SignupEmailCodeRepository;
import br.com.vanep.auth.signup.model.SignupEmailCodeModel;
import br.com.vanep.auth.token.SecureCodes;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class SignupApiControllerTest {

  private static final String VALID_CPF = "39053344705";
  private static final String OTHER_CPF = "52998224725";
  private static final String CODE = "123456";

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private SignupEmailCodeRepository signupCodes;
  @Autowired private SecureCodes codes;
  @Autowired private PasswordSignupService passwordSignupService;
  @MockitoBean private MailService mail;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.webAppContextSetup(context)
            .apply(SecurityMockMvcConfigurers.springSecurity())
            .defaultRequest(get("/").locale(Locale.forLanguageTag("pt-BR")))
            .build();
  }

  @Test
  void clientSignupWithTheCodeCreatesAVerifiedAccountAndSendsNothing() throws Exception {
    persistCode("ana@vanep.com", CODE);
    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Ana","email":"ana@vanep.com","password":"Secret@1",
                     "document":"390.533.447-05","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.email").value("ana@vanep.com"))
        .andExpect(jsonPath("$.emailVerified").value(true));

    UserModel created = users.findByEmail("ana@vanep.com").orElseThrow();
    assertThat(created.getType()).isEqualTo(UserType.CLIENT);
    assertThat(created.getDocument()).isEqualTo(VALID_CPF);
    assertThat(clients.findByUserId(created.getId())).isPresent();
    assertThat(created.isVerified()).isTrue();
    verifyNoInteractions(mail);
  }

  @Test
  void driverSignupCreatesAPendingDriver() throws Exception {
    persistCode("bruno@vanep.com", CODE);
    mockMvc
        .perform(
            post("/api/auth/signup/driver")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Bruno","displayName":" Trans Vans ","email":"bruno@vanep.com",
                     "password":"Secret@1","document":"52998224725","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.emailVerified").value(true));

    UserModel created = users.findByEmail("bruno@vanep.com").orElseThrow();
    assertThat(drivers.findByUserId(created.getId()).orElseThrow())
        .satisfies(
            driver -> {
              assertThat(driver.getApprovalStatus()).isEqualTo(DriverApprovalStatus.PENDING);
              assertThat(driver.getDisplayName()).isEqualTo("Trans Vans");
            });
  }

  @Test
  void assistantSignupIsAccepted() throws Exception {
    persistCode("carla@vanep.com", CODE);
    mockMvc
        .perform(
            post("/api/auth/signup/assistant")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Carla","email":"carla@vanep.com","password":"Secret@1",
                     "document":"11144477735","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isCreated());

    assertThat(users.findByEmail("carla@vanep.com")).isPresent();
  }

  @Test
  void signupRejectsEmailContainingPlus() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Ana","email":"ana+vanep@vanep.com","password":"Secret@1",
                     "document":"390.533.447-05","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(
            jsonPath(
                "$.errors[?(@.field == 'email')].code", contains("user.email.plus_not_allowed")));

    assertThat(users.findByEmail("ana+vanep@vanep.com")).isEmpty();
  }

  @Test
  void invalidFieldsAreReportedOneByOne() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"  ","email":"ana@vanep.com","password":"Secret@1",
                     "document":"11111111111","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.errors[?(@.field == 'name')]").exists())
        .andExpect(
            jsonPath("$.errors[?(@.field == 'document')].message")
                .value("CPF inválido. Verifique os números informados."));

    assertThat(users.count()).isZero();
  }

  @Test
  void weakPasswordReportsEveryMissingRequirement() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Ana","email":"ana@vanep.com","password":"secret",
                     "document":"52998224725","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(
            jsonPath("$.errors[?(@.field == 'password')].message")
                .value(
                    org.hamcrest.Matchers.containsInAnyOrder(
                        "A senha precisa ter ao menos uma letra maiúscula.",
                        "A senha precisa ter ao menos um caractere especial.")));

    assertThat(users.count()).isZero();
  }

  @Test
  void driverSignupIgnoresABasePriceSentByAnOutdatedApp() throws Exception {
    persistCode("bruno@vanep.com", CODE);
    mockMvc
        .perform(
            post("/api/auth/signup/driver")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Bruno","displayName":"Trans Vans","email":"bruno@vanep.com",
                     "password":"Secret@1","document":"52998224725","basePrice":120.00,"acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isCreated());

    assertThat(users.findByEmail("bruno@vanep.com")).isPresent();
  }

  @Test
  void driverSignupRequiresADisplayName() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/signup/driver")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Bruno","displayName":"  ","email":"bruno@vanep.com",
                     "password":"Secret@1","document":"52998224725","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field == 'displayName')]").exists());

    assertThat(users.findByEmail("bruno@vanep.com")).isEmpty();
  }

  @Test
  void termsMustBeAccepted() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Ana","email":"ana@vanep.com","password":"Secret@1",
                     "document":"39053344705","acceptTerms":false,"code":"123456"}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field == 'acceptTerms')]").exists());
  }

  @Test
  void duplicateEmailAndDocumentAnswerWithConflict() throws Exception {
    persistExistingUser();

    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Other","email":"existing@vanep.com","password":"Secret@1",
                     "document":"11144477735","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.signup.email.duplicate"));

    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Other","email":"other@vanep.com","password":"Secret@1",
                     "document":"529.982.247-25","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.signup.document.duplicate"));

    assertThat(users.count()).isEqualTo(1);
  }

  @Test
  void signupListsEveryDuplicatedFieldAtOnce() throws Exception {
    persistExistingUser();

    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Other","email":"existing@vanep.com","password":"Secret@1",
                     "document":"529.982.247-25","phone":"11987654321","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.signup.email.duplicate"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.errors[*].field").value(contains("email", "document", "phone")));

    assertThat(users.count()).isEqualTo(1);
  }

  @Test
  void checkAnswersNoContentWhenNothingIsTaken() throws Exception {
    persistExistingUser();

    mockMvc
        .perform(
            post("/api/auth/signup/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"email":"new@vanep.com","document":"%s","phone":"11911112222"}
                    """
                        .formatted(VALID_CPF)))
        .andExpect(status().isNoContent());
  }

  @Test
  void checkListsEveryTakenFieldWithoutCreatingAnAccount() throws Exception {
    persistExistingUser();

    mockMvc
        .perform(
            post("/api/auth/signup/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"document":"529.982.247-25","phone":"(11) 98765-4321"}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.signup.document.duplicate"))
        .andExpect(jsonPath("$.field").value("document"))
        .andExpect(jsonPath("$.errors[*].field").value(contains("document", "phone")))
        .andExpect(jsonPath("$.errors[1].message").value("Já existe uma conta com este telefone."));

    assertThat(users.count()).isEqualTo(1);
  }

  @Test
  void authRoutesAnswerWithoutATokenAndEvenWithAStaleOne() throws Exception {
    persistCode("ana@vanep.com", CODE);
    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer not-a-valid-token")
                .content(
                    """
                    {"name":"Ana","email":"ana@vanep.com","password":"Secret@1",
                     "document":"39053344705","acceptTerms":true,"code":"123456"}
                    """))
        .andExpect(status().isCreated());
  }

  @Test
  void otherApiRoutesStayProtected() throws Exception {
    mockMvc.perform(get("/api/user/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void signupWithoutACodeIsRejected() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/signup/client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"name":"Ana","email":"ana@vanep.com","password":"Secret@1",
                     "document":"39053344705","acceptTerms":true}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.errors[?(@.field == 'code')]").exists());

    assertThat(users.count()).isZero();
  }

  @Test
  void aWrongCodeCountsAsAnAttemptAndTheRightOneStillWorks() throws Exception {
    persistCode("ana@vanep.com", CODE);

    signUpAna(VALID_CPF, "654321")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("auth.error.invalid_code"));

    assertThat(users.count()).isZero();
    assertThat(signupCodes.findAll())
        .singleElement()
        .satisfies(code -> assertThat(code.getFailedAttempts()).isEqualTo(1));

    signUpAna(VALID_CPF, CODE).andExpect(status().isCreated());
  }

  @Test
  void theRightCodeStopsWorkingAfterFiveWrongOnes() throws Exception {
    persistCode("ana@vanep.com", CODE);
    for (int attempt = 0; attempt < 5; attempt++) {
      signUpAna(VALID_CPF, "654321").andExpect(status().isBadRequest());
    }

    signUpAna(VALID_CPF, CODE)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("auth.error.invalid_code"));

    assertThat(users.count()).isZero();
  }

  @Test
  void theCodeOfAnotherEmailIsNotAccepted() throws Exception {
    persistCode("bia@vanep.com", CODE);

    signUpAna(VALID_CPF, CODE)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("auth.error.invalid_code"));

    assertThat(users.count()).isZero();
  }

  @Test
  void aTakenCpfLeavesTheCodeUsableWithAnotherOne() throws Exception {
    persistExistingUser();
    persistCode("ana@vanep.com", CODE);

    signUpAna(OTHER_CPF, CODE)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.signup.document.duplicate"));

    signUpAna(VALID_CPF, CODE).andExpect(status().isCreated());
  }

  @Test
  void repeatingAFinishedSignupAnswersThatTheEmailIsTaken() throws Exception {
    persistCode("ana@vanep.com", CODE);
    signUpAna(VALID_CPF, CODE).andExpect(status().isCreated());

    signUpAna(VALID_CPF, CODE)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.signup.email.duplicate"));
  }

  @Test
  void aFailureWhileCreatingTheAccountGivesTheCodeBack() {
    persistCode("ana@vanep.com", CODE);
    ClientSignupRequestDTO request = new ClientSignupRequestDTO();
    request.setName("A".repeat(300));
    request.setEmail("ana@vanep.com");
    request.setPassword("Secret@1");
    request.setDocument(VALID_CPF);
    request.setCode(CODE);

    assertThatThrownBy(() -> passwordSignupService.register(UserType.CLIENT, request))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(signupCodes.findAll())
        .singleElement()
        .satisfies(code -> assertThat(code.getConsumedAt()).isNull());
  }

  private ResultActions signUpAna(String document, String code) throws Exception {
    return mockMvc.perform(
        post("/api/auth/signup/client")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"name":"Ana","email":"ana@vanep.com","password":"Secret@1",
                 "document":"%s","acceptTerms":true,"code":"%s"}
                """
                    .formatted(document, code)));
  }

  private void persistCode(String email, String code) {
    Instant now = Instant.now();
    SignupEmailCodeModel signupCode = new SignupEmailCodeModel();
    signupCode.setEmail(email);
    signupCode.setCodeHash(codes.hmac(AuthCodePurpose.SIGNUP_EMAIL, email, code));
    signupCode.setCreatedAt(now);
    signupCode.setExpiresAt(now.plus(Duration.ofMinutes(30)));
    signupCodes.save(signupCode);
  }

  private void persistExistingUser() {
    UserModel existing = new UserModel();
    existing.setType(UserType.CLIENT);
    existing.setName("Existing");
    existing.setEmail("existing@vanep.com");
    existing.setDocument(OTHER_CPF);
    existing.setPhone("11987654321");
    existing.setPassword(passwordEncoder.encode("secret1"));
    users.save(existing);
  }
}
