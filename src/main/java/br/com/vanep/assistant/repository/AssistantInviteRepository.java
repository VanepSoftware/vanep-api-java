package br.com.vanep.assistant.repository;

import br.com.vanep.assistant.enums.AssistantInviteStatus;
import br.com.vanep.assistant.model.AssistantInviteModel;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AssistantInviteRepository extends JpaRepository<AssistantInviteModel, Long> {

  Optional<AssistantInviteModel> findByToken(String token);

  Optional<AssistantInviteModel> findByAssistantIdAndStatus(
      Long assistantId, AssistantInviteStatus status);

  // Only the status: loading the invite fails when its driver was removed.
  @Query(
      """
      select invite.status from AssistantInviteModel invite
      where invite.assistant.id = :assistantId
      order by invite.id desc
      """)
  List<AssistantInviteStatus> findStatusesNewestFirst(Long assistantId, Limit limit);

  @Query(
      """
      select invite.id from AssistantInviteModel invite
      where invite.status = br.com.vanep.assistant.enums.AssistantInviteStatus.PENDING
        and invite.expiresAt <= :now
      order by invite.expiresAt, invite.id
      """)
  List<Long> findOverduePendingIds(Instant now, Limit limit);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update AssistantInviteModel invite
      set invite.status = br.com.vanep.assistant.enums.AssistantInviteStatus.EXPIRED,
        invite.respondedAt = :now
      where invite.id = :id
        and invite.status = br.com.vanep.assistant.enums.AssistantInviteStatus.PENDING
        and invite.expiresAt <= :now
      """)
  int expire(Long id, Instant now);

  boolean existsByDriverIdAndAssistantIdAndStatusAndRespondedAtGreaterThanEqual(
      Long driverId, Long assistantId, AssistantInviteStatus status, Instant respondedAtSince);

  Optional<AssistantInviteModel> findByDriverIdAndAssistantIdAndStatus(
      Long driverId, Long assistantId, AssistantInviteStatus status);

  List<AssistantInviteModel> findByDriverIdAndStatusAndExpiresAtAfterOrderByCreatedAtDesc(
      Long driverId, AssistantInviteStatus status, Instant now);

  /**
   * Drivers the assistant once worked with: distinct drivers of accepted invites, leaving out
   * {@code currentDriverId} (pass -1 when the assistant has no driver now).
   */
  @Query(
      """
      select count(distinct invite.driver.id) from AssistantInviteModel invite
      where invite.assistant.id = :assistantId
        and invite.status = br.com.vanep.assistant.enums.AssistantInviteStatus.ACCEPTED
        and invite.driver.id <> :currentDriverId
      """)
  long countFormerDrivers(Long assistantId, Long currentDriverId);
}
