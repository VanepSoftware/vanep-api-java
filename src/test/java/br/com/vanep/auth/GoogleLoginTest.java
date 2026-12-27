package br.com.vanep.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.assistant.enums.AssistantStatus;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.user.enums.AuthProvider;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.repository.OAuthAccountRepository;
import br.com.vanep.user.repository.UserRepository;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class GoogleLoginTest {

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private OAuthAccountRepository oauthAccounts;
  @Autowired private AssistantRepository assistants;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.webAppContextSetup(context)
            .apply(SecurityMockMvcConfigurers.springSecurity())
            .build();
  }

  @Test
  void loginPageShowsGoogleButtonWhenConfigured() throws Exception {
    mockMvc
        .perform(get("/login"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Entrar com Google")))
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("/oauth2/authorization/google")));
  }

  @Test
  void signupCompleteRedirectsToLoginWhenAnonymous() throws Exception {
    mockMvc.perform(get("/signup/complete")).andExpect(status().is3xxRedirection());
  }

  @Test
  void signupCompleteShowsFormForOidcUser() throws Exception {
    mockMvc
        .perform(
            get("/signup/complete")
                .with(oidcLogin().idToken(t -> t.subject("g-1").claim("email", "new@gmail.com"))))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Complete seu cadastro")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("new@gmail.com")));
  }

  @Test
  void signupCompleteCreatesAccountAndLinksProvider() throws Exception {
    mockMvc
        .perform(
            post("/signup/complete")
                .with(
                    oidcLogin()
                        .idToken(
                            t ->
                                t.subject("g-2")
                                    .claim("email", "buyer@gmail.com")
                                    .claim("name", "Buyer")))
                .with(csrf())
                .param("type", "CLIENT")
                .param("document", "39053344705")
                .param("phone", "11999990000")
                .param("acceptTerms", "true"))
        .andExpect(status().is3xxRedirection());

    var created = users.findByEmail("buyer@gmail.com");
    assertThat(created).isPresent();
    assertThat(created.get().getDocument()).isEqualTo("39053344705");
    assertThat(oauthAccounts.findByProviderAndProviderUid(AuthProvider.GOOGLE, "g-2")).isPresent();
    assertThat(clients.findByUserId(created.get().getId())).isPresent();
  }

  @Test
  void signupCompleteAsDriverCreatesAPendingDriver() throws Exception {
    mockMvc
        .perform(
            post("/signup/complete")
                .with(
                    oidcLogin()
                        .idToken(
                            t ->
                                t.subject("g-9")
                                    .claim("email", "driver@gmail.com")
                                    .claim("name", "Driver")))
                .with(csrf())
                .locale(Locale.forLanguageTag("pt-BR"))
                .param("type", "DRIVER")
                .param("displayName", "Trans Vans")
                .param("document", "52998224725")
                .param("acceptTerms", "true"))
        .andExpect(status().is3xxRedirection());

    var created = users.findByEmail("driver@gmail.com");
    assertThat(created).isPresent();
    assertThat(drivers.findByUserId(created.get().getId()).orElseThrow())
        .satisfies(
            driver -> {
              assertThat(driver.getApprovalStatus()).isEqualTo(DriverApprovalStatus.PENDING);
              assertThat(driver.getDisplayName()).isEqualTo("Trans Vans");
            });
  }

  @Test
  void signupCompleteRejectsADriverWithoutADisplayName() throws Exception {
    mockMvc
        .perform(
            post("/signup/complete")
                .with(
                    oidcLogin()
                        .idToken(
                            t ->
                                t.subject("g-11")
                                    .claim("email", "driver@gmail.com")
                                    .claim("name", "Driver")))
                .with(csrf())
                .locale(Locale.forLanguageTag("pt-BR"))
                .param("type", "DRIVER")
                .param("document", "52998224725")
                .param("acceptTerms", "true"))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("Informe o nome de exibição.")));

    assertThat(users.findByEmail("driver@gmail.com")).isEmpty();
  }

  @Test
  void signupCompleteRejectsAdminType() throws Exception {
    mockMvc
        .perform(
            post("/signup/complete")
                .with(
                    oidcLogin()
                        .idToken(
                            t ->
                                t.subject("g-10")
                                    .claim("email", "admin@gmail.com")
                                    .claim("name", "Admin")))
                .with(csrf())
                .locale(Locale.forLanguageTag("pt-BR"))
                .param("type", "ADMIN")
                .param("document", "52998224725")
                .param("acceptTerms", "true"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("administrador")));

    assertThat(users.findByEmail("admin@gmail.com")).isEmpty();
  }

  @Test
  void signupCompleteRejectsInvalidForm() throws Exception {
    mockMvc
        .perform(
            post("/signup/complete")
                .with(oidcLogin().idToken(t -> t.subject("g-3").claim("email", "x@gmail.com")))
                .with(csrf())
                .param("document", "")
                .param("acceptTerms", "false"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Complete seu cadastro")));

    assertThat(users.findByEmail("x@gmail.com")).isEmpty();
  }

  @Test
  void signupCompleteCreatesUnlinkedAssistant() throws Exception {
    mockMvc
        .perform(
            post("/signup/complete")
                .with(
                    oidcLogin()
                        .idToken(
                            t ->
                                t.subject("g-4")
                                    .claim("email", "assistant@gmail.com")
                                    .claim("name", "Assistant")))
                .with(csrf())
                .param("type", "ASSISTANT")
                .param("document", "52998224725")
                .param("acceptTerms", "true"))
        .andExpect(status().is3xxRedirection());

    var created = users.findByEmail("assistant@gmail.com");
    assertThat(created).isPresent();
    assertThat(created.get().getType()).isEqualTo(UserType.ASSISTANT);
    assertThat(assistants.findByUserId(created.get().getId())).isPresent();
    assertThat(assistants.findByUserId(created.get().getId()).orElseThrow().getStatus())
        .isEqualTo(AssistantStatus.UNLINKED);
    assertThat(assistants.findByUserId(created.get().getId()).orElseThrow().getDriver()).isNull();
    assertThat(oauthAccounts.findByProviderAndProviderUid(AuthProvider.GOOGLE, "g-4")).isPresent();
  }
}
