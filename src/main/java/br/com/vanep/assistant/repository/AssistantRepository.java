package br.com.vanep.assistant.repository;

import br.com.vanep.assistant.model.AssistantModel;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AssistantRepository extends JpaRepository<AssistantModel, Long> {

  Optional<AssistantModel> findByToken(String token);

  Optional<AssistantModel> findByUserId(Long userId);

  // Inviting and expiring an invite both change the assistant and the invite, so they take turns
  // on the assistant.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select assistant from AssistantModel assistant where assistant.user.id = :userId")
  Optional<AssistantModel> lockByUserId(Long userId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      select assistant from AssistantModel assistant
      where assistant.id = (
        select invite.assistant.id from AssistantInviteModel invite where invite.id = :inviteId)
      """)
  Optional<AssistantModel> lockByInviteId(Long inviteId);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update AssistantModel assistant
      set assistant.status = br.com.vanep.assistant.enums.AssistantStatus.UNLINKED,
        assistant.updatedAt = instant
      where assistant.status = br.com.vanep.assistant.enums.AssistantStatus.PENDING
        and assistant.id = (
          select invite.assistant.id from AssistantInviteModel invite where invite.id = :inviteId)
      """)
  int unlinkPendingByInviteId(Long inviteId);

  // Each assistant has its own user and photo, so they are fetched with the list (rule 17).
  @EntityGraph(attributePaths = {"user", "driver.user", "photo"})
  List<AssistantModel> findByDriverId(Long driverId);
}
