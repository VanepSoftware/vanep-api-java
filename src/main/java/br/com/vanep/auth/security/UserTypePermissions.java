package br.com.vanep.auth.security;

import static br.com.vanep.auth.security.PermissionEnum.*;

import br.com.vanep.user.enums.UserType;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

public final class UserTypePermissions {

  private UserTypePermissions() {}

  public static Set<PermissionEnum> findByType(UserType type) {
    return switch (type) {
      case ADMIN -> EnumSet.allOf(PermissionEnum.class);
      case CLIENT ->
          EnumSet.of(
              LIST_DEPENDENTS,
              SHOW_DEPENDENT,
              CREATE_DEPENDENT,
              UPDATE_DEPENDENT,
              DELETE_DEPENDENT,
              CREATE_DRIVER_RATING,
              LIST_CLIENT_CONVERSATIONS);
      case DRIVER ->
          EnumSet.of(
              LIST_ASSISTANTS,
              PAUSE_ASSISTANT,
              RESUME_ASSISTANT,
              REVOKE_ASSISTANT,
              CREATE_ASSISTANT_INVITE,
              CANCEL_ASSISTANT_INVITE,
              CREATE_DRIVER_CNH,
              LIST_DRIVER_CNHS,
              CREATE_DRIVER_DOCUMENT,
              LIST_DRIVER_DOCUMENTS,
              START_TRIP,
              FINISH_TRIP,
              CREATE_CLIENT_RATING,
              LIST_CLIENT_RATINGS,
              SHOW_CLIENT_RATING,
              LIST_DRIVER_CONVERSATIONS);
      case ASSISTANT -> EnumSet.of(SHOW_ASSISTANT, UPDATE_ASSISTANT, REVOKE_ASSISTANT);
    };
  }

  public static Set<String> findValuesByType(UserType type) {
    return findByType(type).stream()
        .map(permission -> permission.value())
        .collect(Collectors.toUnmodifiableSet());
  }
}
