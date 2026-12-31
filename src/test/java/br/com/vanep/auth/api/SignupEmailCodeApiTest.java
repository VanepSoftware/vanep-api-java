package br.com.vanep.auth.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.auth.mail.MailService;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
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
class SignupEmailCodeApiTest {

  private static final String EMAIL = "ana@vanep.com";

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @MockitoBean private MailService mail;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.webAppContextSetup(context)
            .apply(SecurityMockMvcConfigurers.springSecurity())
            .build();
  }

  @Test
  void sendsTheCodeWithoutCreatingAnAccountEvenWithAStaleToken() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/signup/email-code")
                .header("Authorization", "Bearer not-a-valid-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"email":"ana@vanep.com","document":"390.533.447-05","phone":"(11) 98765-4321"}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.expiresInSeconds").value(1800))
        .andExpect(jsonPath("$.resendInSeconds").value(60));

    verify(mail).send(eq(EMAIL), anyString(), eq("email/signup-code"), anyMap());
    assertThat(users.count()).isZero();
  }

  @Test
  void answersWithEveryTakenFieldAndSendsNothing() throws Exception {
    persistUser();

    requestCode("{\"email\":\"EXISTING@vanep.com\",\"document\":\"529.982.247-25\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.signup.email.duplicate"))
        .andExpect(jsonPath("$.errors[*].field").value(contains("email", "document")));

    verify(mail, never()).send(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  void refusesASecondCodeWithinTheCooldown() throws Exception {
    requestCode("{\"email\":\"ana@vanep.com\",\"document\":\"39053344705\"}")
        .andExpect(status().isOk());

    requestCode("{\"email\":\"Ana@Vanep.com\",\"document\":\"39053344705\"}")
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("auth.signup.code.cooldown"))
        .andExpect(jsonPath("$.retryAfter").isString());

    verify(mail, times(1)).send(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  void reportsInvalidFieldsOneByOne() throws Exception {
    requestCode("{\"email\":\"ana+vanep@vanep.com\",\"document\":\"11111111111\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.errors[?(@.field == 'email')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'document')]").exists());

    verify(mail, never()).send(anyString(), anyString(), anyString(), anyMap());
  }

  private ResultActions requestCode(String body) throws Exception {
    return mockMvc.perform(
        post("/api/auth/signup/email-code").contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private void persistUser() {
    UserModel existing = new UserModel();
    existing.setType(UserType.CLIENT);
    existing.setName("Existing");
    existing.setEmail("existing@vanep.com");
    existing.setDocument("52998224725");
    existing.setPassword("encoded");
    users.save(existing);
  }
}
