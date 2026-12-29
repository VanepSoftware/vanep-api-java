package br.com.vanep.auth.security;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.user.enums.UserType;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

class PreAuthorizePermissionsTest {

  private static final Pattern AUTHORITY_CALL =
      Pattern.compile("has(?:Any|All)?Authorit(?:y|ies)\\(([^)]*)\\)");
  private static final Pattern QUOTED = Pattern.compile("'([^']*)'");

  @Test
  void everyPermissionInPreAuthorizeExistsInTheEnum() {
    Set<String> used = new TreeSet<>();
    findExpressions().forEach(expression -> used.addAll(findAuthorities(expression)));

    assertThat(used).contains("approve_driver", "list_client_conversations");
    assertThat(UserTypePermissions.findValuesByType(UserType.ADMIN)).containsAll(used);
  }

  private static Stream<String> findExpressions() {
    var scanner = new ClassPathScanningCandidateComponentProvider(false);
    scanner.addIncludeFilter(new AnnotationTypeFilter(Component.class));
    return scanner.findCandidateComponents("br.com.vanep").stream()
        .map(bean -> Objects.requireNonNull(bean.getBeanClassName()))
        .map(name -> ClassUtils.resolveClassName(name, null))
        .flatMap(
            type ->
                Stream.concat(
                    Stream.ofNullable(type.getAnnotation(PreAuthorize.class)),
                    Arrays.stream(type.getDeclaredMethods())
                        .map(method -> method.getAnnotation(PreAuthorize.class))
                        .filter(Objects::nonNull)))
        .map(annotation -> annotation.value());
  }

  private static Set<String> findAuthorities(String expression) {
    Set<String> authorities = new TreeSet<>();
    Matcher calls = AUTHORITY_CALL.matcher(expression);
    while (calls.find()) {
      QUOTED.matcher(calls.group(1)).results().forEach(match -> authorities.add(match.group(1)));
    }
    return authorities;
  }
}
