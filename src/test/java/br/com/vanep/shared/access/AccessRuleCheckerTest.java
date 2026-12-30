package br.com.vanep.shared.access;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

class AccessRuleCheckerTest {

  private final AccessRuleChecker checker =
      new AccessRuleChecker(
          name ->
              switch (name) {
                case "sampleAccess" -> SampleAccess.class;
                case "sampleService" -> SampleService.class;
                default -> null;
              });

  @ParameterizedTest
  @ValueSource(
      strings = {
        "isAuthenticated()",
        "hasRole('ADMIN')",
        "hasAnyRole('ADMIN', 'DRIVER')",
        "@sampleAccess.update(#token, authentication)"
      })
  void acceptsTheAllowedShapes(String rule) {
    assertThat(checker.findProblems(route("update"), rule)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "@missingAccess.update(#token, authentication) | unknown access policy",
        "@sampleAccess.remove(#token, authentication) | has no boolean remove",
        "@sampleAccess.describe(#token, authentication) | has no boolean describe",
        "@sampleAccess.update(#vehicle, authentication) | unknown parameter #vehicle",
        "@sampleAccess.update(#token) | does not pass the authentication",
        "@sampleService.update(#token, authentication) | is not an <Resource>Access",
        "hasRole('DRIVR') | unknown user type DRIVR",
        "hasAnyRole('ADMIN', 'ROLE_DRIVER') | unknown user type ROLE_DRIVER",
        "hasRole('ADMIN') or @sampleAccess.update(#token, authentication) | neither a user type",
        "permitAll() | neither a user type"
      })
  void refusesABrokenRule(String rule, String problem) {
    assertThat(checker.findProblems(route("update"), rule))
        .anySatisfy(found -> assertThat(found).contains(problem));
  }

  @Test
  void aRouteWithoutRuleHasNone() {
    assertThat(AccessRuleChecker.findRule(route("update"))).isEmpty();
    assertThat(AccessRuleChecker.findRule(route("create"))).contains("hasRole('DRIVER')");
  }

  @Test
  void findsTheIdentifiersOfAPathAFilterAndABody() {
    assertThat(findUnchecked("update", "/samples/{token}", "hasRole('DRIVER')"))
        .containsExactly("token");
    assertThat(findUnchecked("list", "/samples", "hasAnyRole('ADMIN', 'DRIVER')"))
        .containsExactly("driverToken");
    assertThat(findUnchecked("create", "/samples", "hasRole('DRIVER')"))
        .containsExactlyInAnyOrder("schoolToken", "vehicleToken");
  }

  @Test
  void anAdminOnlyRouteMayReceiveAnyIdentifier() {
    assertThat(findUnchecked("update", "/samples/{token}", "hasRole('ADMIN')")).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "hasAuthority('update_vehicle')",
        "hasAnyAuthority('a', 'b')",
        "@sec.isVehicleOwner(#token, authentication)",
        "@assistantSecurity.ownsInvite(#token, authentication)"
      })
  void recognizesTheRulesBeingReplaced(String rule) {
    assertThat(AccessRuleChecker.isLegacyRule(rule)).isTrue();
  }

  private static Set<String> findUnchecked(String method, String path, String rule) {
    return AccessRuleChecker.findUncheckedIdentifiers(route(method), path, rule);
  }

  private static Method route(String name) {
    return Arrays.stream(SampleController.class.getDeclaredMethods())
        .filter(method -> method.getName().equals(name))
        .findFirst()
        .orElseThrow();
  }

  static class SampleController {

    public void update(@PathVariable String token, Authentication authentication) {}

    public void list(@RequestParam(name = "driver") String driverToken) {}

    @PreAuthorize("hasRole('DRIVER')")
    public void create(@RequestBody SampleRequest request) {}
  }

  record SampleRequest(String name, String vehicleToken, List<SampleItem> items) {}

  record SampleItem(String schoolToken) {}

  static class SampleService {

    public boolean update(String token, Authentication authentication) {
      return true;
    }
  }
}
