package br.com.vanep.auth.security;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.user.enums.UserType;
import org.junit.jupiter.api.Test;

class UserTypePermissionsTest {

  @Test
  void adminHoldsEveryPermission() {
    assertThat(UserTypePermissions.findByType(UserType.ADMIN))
        .containsExactlyInAnyOrder(PermissionEnum.values());
  }

  @Test
  void clientHoldsExactlyThesePermissions() {
    assertThat(UserTypePermissions.findValuesByType(UserType.CLIENT))
        .containsExactlyInAnyOrder(
            "list_dependents",
            "show_dependent",
            "create_dependent",
            "update_dependent",
            "delete_dependent",
            "create_driver_rating",
            "list_client_conversations");
  }

  @Test
  void driverHoldsExactlyThesePermissions() {
    assertThat(UserTypePermissions.findValuesByType(UserType.DRIVER))
        .containsExactlyInAnyOrder(
            "list_assistants",
            "pause_assistant",
            "resume_assistant",
            "revoke_assistant",
            "create_assistant_invite",
            "cancel_assistant_invite",
            "create_driver_cnh",
            "list_driver_cnhs",
            "create_driver_document",
            "list_driver_documents",
            "start_trip",
            "finish_trip",
            "create_client_rating",
            "list_client_ratings",
            "show_client_rating",
            "list_driver_conversations");
  }

  @Test
  void assistantHoldsExactlyThesePermissions() {
    assertThat(UserTypePermissions.findValuesByType(UserType.ASSISTANT))
        .containsExactlyInAnyOrder("show_assistant", "update_assistant", "revoke_assistant");
  }
}
