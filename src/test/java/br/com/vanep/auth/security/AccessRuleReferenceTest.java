package br.com.vanep.auth.security;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.shared.access.AccessRuleChecker;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.ClassUtils;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Reads the access rule of every {@code /api} route (constitution rule 22). */
@SpringBootTest
@ActiveProfiles("test")
class AccessRuleReferenceTest {

  /** Routes still on a stored permission or on {@code @sec}. This list only shrinks (VAN-159). */
  private static final Map<String, Set<String>> PENDING =
      Map.ofEntries(
          Map.entry(
              "AssistantController",
              Set.of(
                  "cancelInvite",
                  "createInvite",
                  "downloadPhoto",
                  "list",
                  "pause",
                  "resume",
                  "revokeByDriver",
                  "uploadPhoto")),
          Map.entry(
              "ClientController",
              Set.of("delete", "downloadPhoto", "get", "list", "update", "uploadPhoto")),
          Map.entry("ClientDriverContractController", Set.of("list")),
          Map.entry(
              "ClientDriverController",
              Set.of("block", "create", "delete", "get", "list", "restore", "unblock")),
          Map.entry("ClientRatingController", Set.of("create", "delete", "get", "list")),
          Map.entry("ContractController", Set.of("delete", "get", "list", "restore", "update")),
          Map.entry(
              "ContractDocumentController",
              Set.of("downloadDocument", "downloadSignedDocument", "retry", "summary")),
          Map.entry("ContractSignatureController", Set.of("findLink", "refuse", "retrySending")),
          Map.entry("ConversationController", Set.of("history", "historyAfter", "mine", "send")),
          Map.entry(
              "CountryController", Set.of("create", "delete", "get", "list", "restore", "update")),
          Map.entry(
              "DependentController",
              Set.of(
                  "create",
                  "delete",
                  "findSchoolDays",
                  "getByToken",
                  "list",
                  "replaceSchoolDays",
                  "restore",
                  "update")),
          Map.entry(
              "DriverCnhController",
              Set.of(
                  "correctData",
                  "create",
                  "delete",
                  "downloadFile",
                  "get",
                  "list",
                  "restore",
                  "updateStatus",
                  "uploadFile")),
          Map.entry("DriverComplianceController", Set.of("countQueues", "findDriver", "findQueue")),
          Map.entry(
              "DriverController",
              Set.of("delete", "downloadPhoto", "get", "list", "restore", "update", "uploadPhoto")),
          Map.entry(
              "DriverDocumentController",
              Set.of(
                  "correctData",
                  "create",
                  "delete",
                  "downloadFile",
                  "get",
                  "list",
                  "restore",
                  "updateStatus",
                  "uploadFile")),
          Map.entry(
              "DriverOnboardingController",
              Set.of("approveDriver", "listPendingDrivers", "rejectDriver")),
          Map.entry("DriverRatingController", Set.of("create", "delete", "get", "list", "status")),
          Map.entry("DriverTripController", Set.of("finish", "start")),
          Map.entry("FeatureFlagController", Set.of("listSettings", "updateSetting")),
          Map.entry("NotificationController", Set.of("markRead")),
          Map.entry(
              "SchoolController", Set.of("create", "delete", "get", "list", "restore", "update")),
          Map.entry(
              "SchoolTransportCredentialController", Set.of("findToday", "findTodayForContract")),
          Map.entry(
              "TripController", Set.of("create", "delete", "get", "list", "restore", "update")),
          Map.entry("UserController", Set.of("get", "search")),
          Map.entry(
              "VehicleController",
              Set.of(
                  "create",
                  "delete",
                  "downloadPhotoFront",
                  "downloadPhotoSide",
                  "get",
                  "list",
                  "restore",
                  "update",
                  "uploadPhotoFront",
                  "uploadPhotoSide")),
          Map.entry(
              "VehicleDocumentController",
              Set.of(
                  "correctData",
                  "create",
                  "delete",
                  "downloadFile",
                  "get",
                  "listByVehicle",
                  "restore",
                  "updateStatus",
                  "uploadFile")));

  /** Controllers that VAN-159 deletes instead of migrating. */
  private static final Set<String> REMOVED_BY_THE_CLEANUP =
      Set.of("PermissionController", "RoleController", "RolePermissionController");

  /** Routes that need no sign-in. */
  private static final Map<String, Set<String>> PUBLIC =
      Map.ofEntries(
          Map.entry("AutentiqueWebhookController", Set.of("receive")),
          Map.entry(
              "EmailCodeApiController",
              Set.of("forgotPassword", "resendVerification", "resetPassword", "verifyEmail")),
          Map.entry("FamilyInviteController", Set.of("preview")),
          Map.entry(
              "SignupApiController",
              Set.of(
                  "checkDuplicates",
                  "completeGoogleSignup",
                  "registerAssistant",
                  "registerClient",
                  "registerDriver")));

  /**
   * Routes open to any signed-in user, or whose service checks the user type. A new route states
   * its rule instead of joining this list.
   */
  private static final Map<String, Set<String>> SIGNED_IN =
      Map.ofEntries(
          Map.entry(
              "AssistantController",
              Set.of(
                  "acceptPendingInvite",
                  "getMe",
                  "getPendingInvite",
                  "myStudents",
                  "myVans",
                  "rejectPendingInvite",
                  "revokeSelf")),
          Map.entry("CepLookupController", Set.of("lookup")),
          Map.entry("CityController", Set.of("get", "list")),
          Map.entry("ClientController", Set.of("getMe")),
          Map.entry("ClientDayController", Set.of("myDay")),
          Map.entry("ClientDriverController", Set.of("mine")),
          Map.entry(
              "ClientProposalController",
              Set.of("accept", "decline", "findChain", "findMineByToken", "requestAdjustment")),
          Map.entry(
              "ClientServiceRequestController",
              Set.of("findMine", "findMineByToken", "send", "withdraw")),
          Map.entry("ContractController", Set.of("countMine", "listMine")),
          Map.entry("ContractReadinessController", Set.of("findMine")),
          Map.entry("DeviceTokenController", Set.of("register", "unregister")),
          Map.entry("DriverComplianceController", Set.of("findMine")),
          Map.entry(
              "DriverController",
              Set.of(
                  "getMe", "profile", "ratings", "recommended", "search", "updateMyAvailability")),
          Map.entry("DriverFamiliesController", Set.of("findMyFamilies")),
          Map.entry("DriverOccupancyController", Set.of("findMyOccupancy")),
          Map.entry(
              "DriverOnboardingController", Set.of("getMyOnboardingStatus", "submitMyOnboarding")),
          Map.entry(
              "DriverProposalController",
              Set.of("findChain", "findMineByToken", "keepCurrent", "send", "withdraw")),
          Map.entry("DriverServiceAreaController", Set.of("findMyAreas", "replaceMyAreas")),
          Map.entry(
              "DriverServiceRequestController",
              Set.of("decline", "findMine", "findMineByToken", "open")),
          Map.entry("DriverStudentController", Set.of("findMyStudents")),
          Map.entry("DriverTripController", Set.of("today")),
          Map.entry("FamilyInviteController", Set.of("accept", "findGroupInvite", "inviteFamily")),
          Map.entry("FamilyMatchController", Set.of("dismiss", "merge")),
          Map.entry("FeatureFlagController", Set.of("findForCaller")),
          Map.entry("NotificationController", Set.of("markAllRead", "mine", "unreadCount")),
          Map.entry(
              "PersonalAddressController",
              Set.of("clearMyAddress", "findMyAddress", "replaceMyAddress")),
          Map.entry("ProfileController", Set.of("me", "patchMe", "requestEmailChange")),
          Map.entry("SchoolResolveController", Set.of("resolve")),
          Map.entry("StateController", Set.of("get", "list")),
          Map.entry(
              "UnlinkedPassengerController",
              Set.of(
                  "create", "delete", "findMine", "findMineByToken", "replaceSchedule", "update")),
          Map.entry("VehicleController", Set.of("createMine", "listMine")));

  /** Routes by user type that receive an identifier, with the reason why that is safe. */
  private static final Map<String, String> CHECKED_BY_THE_SERVICE = Map.ofEntries();

  private record Route(String name, String path, Method method, @Nullable String rule) {}

  @Autowired private ApplicationContext context;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping mapping;

  private Map<String, Route> routes;

  @BeforeEach
  void readRoutes() {
    routes = new TreeMap<>();
    mapping
        .getHandlerMethods()
        .forEach(
            (info, handler) -> {
              Class<?> controller = ClassUtils.getUserClass(handler.getBeanType());
              String path = info.getPatternValues().iterator().next();
              if (!path.startsWith("/api/")
                  || !controller.getPackageName().startsWith("br.com.vanep")
                  || REMOVED_BY_THE_CLEANUP.contains(controller.getSimpleName())) {
                return;
              }
              Method method = handler.getMethod();
              String name = controller.getSimpleName() + "." + method.getName();
              String rule = AccessRuleChecker.findRule(method).orElse(null);
              Route previous = routes.put(name, new Route(name, path, method, rule));
              assertThat(previous).as("two routes named " + name).isNull();
            });
  }

  @Test
  void everyRuleExistsInTheCode() {
    AccessRuleChecker checker =
        new AccessRuleChecker(
            bean ->
                context.containsBean(bean) ? ClassUtils.getUserClass(context.getBean(bean)) : null);
    Map<String, Object> problems = new TreeMap<>();
    routes.values().stream()
        .filter(route -> route.rule() != null && !AccessRuleChecker.isLegacyRule(route.rule()))
        .forEach(
            route -> {
              var found = checker.findProblems(route.method(), route.rule());
              if (!found.isEmpty()) {
                problems.put(route.name(), found);
              }
            });

    assertThat(problems).isEmpty();
  }

  @Test
  void onlyTheKnownPublicRoutesHaveNoRule() {
    assertThat(findNames(route -> route.rule() == null)).isEqualTo(flatten(PUBLIC));
  }

  @Test
  void aNewRouteDoesNotSettleForBeingSignedIn() {
    assertThat(findNames(route -> AccessRuleChecker.SIGNED_IN.equals(route.rule())))
        .isEqualTo(flatten(SIGNED_IN));
  }

  @Test
  void onlyThePendingRoutesUseTheRulesBeingReplaced() {
    assertThat(
            findNames(
                route -> route.rule() != null && AccessRuleChecker.isLegacyRule(route.rule())))
        .isEqualTo(flatten(PENDING));
  }

  @Test
  void aRuleByUserTypeThatReceivesAnIdentifierIsAKnownException() {
    assertThat(
            findNames(
                route ->
                    route.rule() != null
                        && !AccessRuleChecker.findUncheckedIdentifiers(
                                route.method(), route.path(), route.rule())
                            .isEmpty()))
        .isEqualTo(new TreeSet<>(CHECKED_BY_THE_SERVICE.keySet()));
  }

  private Set<String> findNames(Predicate<Route> condition) {
    return routes.values().stream()
        .filter(condition)
        .map(route -> route.name())
        .collect(Collectors.toCollection(() -> new TreeSet<>()));
  }

  private static Set<String> flatten(Map<String, Set<String>> routesByController) {
    return routesByController.entrySet().stream()
        .flatMap(entry -> entry.getValue().stream().map(name -> entry.getKey() + "." + name))
        .collect(Collectors.toCollection(() -> new TreeSet<>()));
  }
}
