package br.com.vanep.auth.config;

import br.com.vanep.auth.oauth.GoogleIdTokenValidator;
import br.com.vanep.auth.oauth.OAuthAccountService;
import br.com.vanep.auth.oauth.OAuthLoginSuccessHandler;
import br.com.vanep.auth.oauth.VanepOidcUserService;
import br.com.vanep.auth.oauth.grant.MobileClientAuthenticationConverter;
import br.com.vanep.auth.oauth.grant.MobileClientAuthenticationProvider;
import br.com.vanep.auth.oauth.grant.MobileGoogleGrantAuthenticationConverter;
import br.com.vanep.auth.oauth.grant.MobileGoogleGrantAuthenticationProvider;
import br.com.vanep.auth.oauth.grant.MobileGrantTokenIssuer;
import br.com.vanep.auth.oauth.grant.MobilePasswordGrantAuthenticationConverter;
import br.com.vanep.auth.oauth.grant.MobilePasswordGrantAuthenticationProvider;
import br.com.vanep.auth.oauth.grant.MobileTokenErrorResponseHandler;
import br.com.vanep.auth.security.ApiAccessDeniedHandler;
import br.com.vanep.auth.security.ApiAuthenticationEntryPoint;
import br.com.vanep.auth.security.LoginActivityService;
import br.com.vanep.auth.security.LoginAttemptService;
import br.com.vanep.auth.security.UserBoundPasswordAuthenticationProvider;
import br.com.vanep.auth.security.UserPasswordEncoder;
import br.com.vanep.auth.security.UserPasswordRehashService;
import br.com.vanep.auth.security.UserTypePermissions;
import br.com.vanep.auth.security.VanepUserDetailsService;
import br.com.vanep.auth.signup.SignupTicketService;
import br.com.vanep.user.enums.UserType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

  public static final String API_PATH_PATTERN = "/api/**";

  public static final RequestMatcher API_REQUEST_MATCHER =
      PathPatternRequestMatcher.withDefaults().matcher(API_PATH_PATTERN);

  @Bean
  public JwtAuthenticationConverter jwtAuthenticationConverter() {
    JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(
        jwt -> {
          Collection<GrantedAuthority> authorities = new ArrayList<>(scopes.convert(jwt));
          Object roles = jwt.getClaim("roles");
          if (roles instanceof Collection<?> values) {
            values.forEach(role -> authorities.add(new SimpleGrantedAuthority(role.toString())));
          }
          findUserType(jwt).stream()
              .flatMap(type -> UserTypePermissions.findValuesByType(type).stream())
              .forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission)));
          return authorities;
        });
    return converter;
  }

  static Optional<UserType> findUserType(Jwt jwt) {
    String claim = jwt.getClaimAsString("user_type");
    return Arrays.stream(UserType.values()).filter(type -> type.name().equals(claim)).findFirst();
  }

  @Bean
  @Order(1)
  public SecurityFilterChain authorizationServerSecurityFilterChain(
      HttpSecurity http,
      JwtAuthenticationConverter jwtAuthenticationConverter,
      RegisteredClientRepository registeredClients,
      AuthorizationServerSettings authorizationServerSettings,
      OAuth2AuthorizationService authorizations,
      OAuth2TokenGenerator<?> tokenGenerator,
      VanepUserDetailsService userDetailsService,
      UserPasswordEncoder userPasswords,
      UserPasswordRehashService rehash,
      LoginAttemptService loginAttempts,
      LoginActivityService loginActivity,
      GoogleIdTokenValidator googleIdTokenValidator,
      OAuthAccountService oauthAccounts,
      SignupTicketService signupTickets,
      MessageSource messages,
      @Value("${vanep.oauth.mobile-client.id:vanep-mobile}") String mobileClientId)
      throws Exception {
    OAuth2AuthorizationServerConfigurer authorizationServer =
        new OAuth2AuthorizationServerConfigurer();
    RequestMatcher endpointsMatcher = authorizationServer.getEndpointsMatcher();
    MobileGrantTokenIssuer tokenIssuer = new MobileGrantTokenIssuer(authorizations, tokenGenerator);

    http.securityMatcher(endpointsMatcher)
        .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
        .csrf(csrf -> csrf.ignoringRequestMatchers(endpointsMatcher))
        .with(
            authorizationServer,
            server ->
                server
                    .clientAuthentication(
                        clientAuthentication ->
                            clientAuthentication
                                .authenticationConverter(
                                    new MobileClientAuthenticationConverter(
                                        authorizationServerSettings))
                                .authenticationProvider(
                                    new MobileClientAuthenticationProvider(
                                        registeredClients, mobileClientId)))
                    .tokenEndpoint(
                        tokenEndpoint ->
                            tokenEndpoint
                                .accessTokenRequestConverter(
                                    new MobilePasswordGrantAuthenticationConverter())
                                .accessTokenRequestConverter(
                                    new MobileGoogleGrantAuthenticationConverter())
                                .authenticationProvider(
                                    new MobilePasswordGrantAuthenticationProvider(
                                        userDetailsService,
                                        userPasswords,
                                        rehash,
                                        tokenIssuer,
                                        loginAttempts,
                                        loginActivity,
                                        messages))
                                .authenticationProvider(
                                    new MobileGoogleGrantAuthenticationProvider(
                                        googleIdTokenValidator,
                                        oauthAccounts,
                                        signupTickets,
                                        tokenIssuer,
                                        messages))
                                .errorResponseHandler(new MobileTokenErrorResponseHandler())))
        .exceptionHandling(
            exceptions ->
                exceptions.defaultAuthenticationEntryPointFor(
                    new LoginUrlAuthenticationEntryPoint("/login"),
                    new MediaTypeRequestMatcher(MediaType.TEXT_HTML)))
        .oauth2ResourceServer(
            resourceServer ->
                resourceServer.jwt(
                    jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)));

    return http.build();
  }

  /**
   * Ahead of the {@code /api/**} chain and without a resource server, so a stale Bearer token does
   * not turn the public invite preview into a {@code 401}.
   */
  @Bean
  @Order(2)
  public SecurityFilterChain familyInvitePreviewSecurityFilterChain(HttpSecurity http)
      throws Exception {
    http.securityMatcher(
            PathPatternRequestMatcher.withDefaults()
                .matcher(HttpMethod.GET, "/api/family-invites/*"))
        .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
        .csrf(csrf -> csrf.disable())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
    return http.build();
  }

  /**
   * Ahead of the {@code /api/**} chain and without a resource server, so a stale Bearer token from
   * the app does not turn a public account call into a {@code 401}.
   */
  @Bean
  @Order(3)
  public SecurityFilterChain authApiSecurityFilterChain(HttpSecurity http) throws Exception {
    http.securityMatcher("/api/auth/**")
        .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
        .csrf(csrf -> csrf.disable())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

    return http.build();
  }

  /**
   * Ahead of the {@code /api/**} chain and without a resource server: Autentique has no user token,
   * and the webhook checks its signature itself.
   */
  @Bean
  @Order(4)
  public SecurityFilterChain autentiqueWebhookSecurityFilterChain(HttpSecurity http)
      throws Exception {
    http.securityMatcher(
            PathPatternRequestMatcher.withDefaults()
                .matcher(HttpMethod.POST, "/api/webhooks/autentique"))
        .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
        .csrf(csrf -> csrf.disable())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
    return http.build();
  }

  @Bean
  @Order(5)
  public SecurityFilterChain apiSecurityFilterChain(
      HttpSecurity http,
      JwtAuthenticationConverter jwtAuthenticationConverter,
      ApiAuthenticationEntryPoint apiAuthenticationEntryPoint,
      ApiAccessDeniedHandler apiAccessDeniedHandler)
      throws Exception {
    http.securityMatcher(API_PATH_PATTERN)
        .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
        .csrf(csrf -> csrf.disable())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .exceptionHandling(
            exceptions ->
                exceptions
                    .authenticationEntryPoint(apiAuthenticationEntryPoint)
                    .accessDeniedHandler(apiAccessDeniedHandler))
        .oauth2ResourceServer(
            resourceServer ->
                resourceServer
                    .authenticationEntryPoint(apiAuthenticationEntryPoint)
                    .accessDeniedHandler(apiAccessDeniedHandler)
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)));

    return http.build();
  }

  @Bean
  @Order(6)
  public SecurityFilterChain defaultSecurityFilterChain(
      HttpSecurity http,
      @Value("${vanep.remember-me.key}") String rememberMeKey,
      ObjectProvider<ClientRegistrationRepository> clientRegistrationRepository,
      VanepOidcUserService oidcUserService,
      OAuthLoginSuccessHandler oauthLoginSuccessHandler,
      VanepUserDetailsService userDetailsService,
      UserPasswordEncoder userPasswords,
      UserPasswordRehashService rehash)
      throws Exception {
    http.authenticationProvider(
            UserBoundPasswordAuthenticationProvider.create(
                userDetailsService, userPasswords, rehash))
        .authorizeHttpRequests(
            authorize ->
                authorize
                    .requestMatchers("/login", "/error", "/css/**", "/images/**", "/webjars/**")
                    .permitAll()
                    .requestMatchers(
                        "/signup", "/signup/client", "/signup/driver", "/signup/assistant")
                    .permitAll()
                    .requestMatchers(
                        "/verify-email",
                        "/verify-email/resend",
                        "/forgot-password",
                        "/reset-password")
                    .permitAll()
                    .requestMatchers("/auth/sso-logout")
                    .permitAll()
                    .requestMatchers("/actuator/health", "/actuator/info", "/actuator/mappings")
                    .permitAll()
                    .requestMatchers("/actuator/metrics/**")
                    .hasRole("ADMIN")
                    .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .formLogin(form -> form.loginPage("/login").usernameParameter("email").permitAll())
        .rememberMe(remember -> remember.key(rememberMeKey).rememberMeParameter("remember-me"))
        .logout(logout -> logout.logoutSuccessUrl("/login?logout").permitAll());

    if (clientRegistrationRepository.getIfAvailable() != null) {
      http.oauth2Login(
          oauth ->
              oauth
                  .loginPage("/login")
                  .userInfoEndpoint(userInfo -> userInfo.oidcUserService(oidcUserService))
                  .successHandler(oauthLoginSuccessHandler));
    }

    return http.build();
  }
}
