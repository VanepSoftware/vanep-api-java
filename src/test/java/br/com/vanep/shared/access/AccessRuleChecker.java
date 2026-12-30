package br.com.vanep.shared.access;

import br.com.vanep.user.enums.UserType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Reads the {@code @PreAuthorize} of a route, a text that the compiler does not check, and tells
 * what is wrong with it.
 */
public final class AccessRuleChecker {

  public static final String SIGNED_IN = "isAuthenticated()";

  private static final Pattern ROLES = Pattern.compile("has(?:Role|AnyRole)\\(([^()]*)\\)");
  private static final Pattern QUOTED = Pattern.compile("'([^']*)'");
  private static final Pattern POLICY = Pattern.compile("@(\\w+)\\.(\\w+)\\(([^()]*)\\)");
  private static final Pattern PATH_VARIABLE = Pattern.compile("\\{(\\w+)}");
  private static final String AUTHENTICATION = "authentication";

  private final Function<String, @Nullable Class<?>> findBeanType;

  public AccessRuleChecker(Function<String, @Nullable Class<?>> findBeanType) {
    this.findBeanType = findBeanType;
  }

  public static Optional<String> findRule(Method route) {
    return Optional.ofNullable(
            AnnotatedElementUtils.findMergedAnnotation(route, PreAuthorize.class))
        .or(
            () ->
                Optional.ofNullable(
                    AnnotatedElementUtils.findMergedAnnotation(
                        route.getDeclaringClass(), PreAuthorize.class)))
        .map(PreAuthorize::value);
  }

  public static boolean isLegacyRule(String rule) {
    return rule.contains("hasAuthority")
        || rule.contains("hasAnyAuthority")
        || rule.contains("@sec.")
        || rule.contains("@assistantSecurity.");
  }

  public List<String> findProblems(Method route, String rule) {
    if (rule.equals(SIGNED_IN)) {
      return List.of();
    }
    Matcher roles = ROLES.matcher(rule);
    if (roles.matches()) {
      return findUnknownRoles(roles.group(1));
    }
    Matcher policy = POLICY.matcher(rule);
    if (policy.matches()) {
      return findPolicyProblems(route, policy.group(1), policy.group(2), policy.group(3));
    }
    return List.of("the rule is neither a user type nor a single access policy: " + rule);
  }

  /** The identifiers that a rule by user type leaves for the service to check. */
  public static Set<String> findUncheckedIdentifiers(Method route, String path, String rule) {
    Matcher roles = ROLES.matcher(rule);
    if (!roles.matches() || findQuoted(roles.group(1)).equals(List.of(UserType.ADMIN.name()))) {
      return Set.of();
    }
    Set<String> identifiers = new TreeSet<>();
    PATH_VARIABLE.matcher(path).results().forEach(match -> identifiers.add(match.group(1)));
    for (int index = 0; index < route.getParameterCount(); index++) {
      Parameter parameter = route.getParameters()[index];
      if (parameter.isAnnotationPresent(RequestParam.class)) {
        findParameterNames(parameter)
            .filter(name -> isIdentifier(name))
            .forEach(name -> identifiers.add(name));
      } else {
        collectBodyIdentifiers(
            ResolvableType.forMethodParameter(route, index), identifiers, new HashSet<>());
      }
    }
    return identifiers;
  }

  private static List<String> findUnknownRoles(String arguments) {
    List<String> roles = findQuoted(arguments);
    if (roles.isEmpty()) {
      return List.of("the rule names no user type");
    }
    Set<String> known = new HashSet<>();
    Arrays.stream(UserType.values()).forEach(type -> known.add(type.name()));
    return roles.stream()
        .filter(role -> !known.contains(role))
        .map(role -> "unknown user type " + role)
        .toList();
  }

  private List<String> findPolicyProblems(
      Method route, String beanName, String methodName, String arguments) {
    Class<?> policy = findBeanType.apply(beanName);
    if (policy == null) {
      return List.of("unknown access policy @" + beanName);
    }
    List<String> problems = new ArrayList<>();
    if (!policy.getSimpleName().endsWith("Access")
        || !policy.getPackageName().endsWith(".access")) {
      problems.add(policy.getName() + " is not an <Resource>Access in an access package");
    }
    List<Class<?>> types = new ArrayList<>();
    for (String argument : arguments.split("\\s*,\\s*")) {
      if (argument.equals(AUTHENTICATION)) {
        types.add(Authentication.class);
        continue;
      }
      Optional<Parameter> parameter =
          Arrays.stream(route.getParameters())
              .filter(candidate -> argument.equals("#" + candidate.getName()))
              .findFirst();
      if (parameter.isEmpty()) {
        problems.add("unknown parameter " + argument);
        return problems;
      }
      types.add(parameter.get().getType());
    }
    if (!types.contains(Authentication.class)) {
      problems.add("the rule does not pass the authentication to the policy");
    }
    if (!declaresRule(policy, methodName, types)) {
      problems.add("@" + beanName + " has no boolean " + methodName + types);
    }
    return problems;
  }

  private static boolean declaresRule(Class<?> policy, String name, List<Class<?>> types) {
    return Arrays.stream(policy.getMethods())
        .filter(method -> method.getName().equals(name))
        .filter(method -> method.getReturnType() == boolean.class)
        .anyMatch(method -> List.of(method.getParameterTypes()).equals(types));
  }

  private static void collectBodyIdentifiers(
      ResolvableType type, Set<String> identifiers, Set<Class<?>> visited) {
    for (ResolvableType generic : type.getGenerics()) {
      collectBodyIdentifiers(generic, identifiers, visited);
    }
    Class<?> body = type.resolve(Object.class);
    if (!body.getPackageName().startsWith("br.com.vanep") || body.isEnum() || !visited.add(body)) {
      return;
    }
    for (Field field : body.getDeclaredFields()) {
      if (Modifier.isStatic(field.getModifiers())) {
        continue;
      }
      if (isIdentifier(field.getName())) {
        identifiers.add(field.getName());
      }
      collectBodyIdentifiers(ResolvableType.forField(field, type), identifiers, visited);
    }
  }

  private static Stream<String> findParameterNames(Parameter parameter) {
    return Stream.of(parameter.getName(), parameter.getAnnotation(RequestParam.class).name());
  }

  private static boolean isIdentifier(String name) {
    return name.toLowerCase(Locale.ROOT).endsWith("token");
  }

  private static List<String> findQuoted(String text) {
    return QUOTED.matcher(text).results().map(match -> match.group(1)).toList();
  }
}
