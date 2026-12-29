package br.com.vanep.servicerequest.repository;

import br.com.vanep.servicerequest.enums.ServiceRequestDeclineReason;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.enums.ServiceRequestWithdrawalReason;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ServiceRequestRepository extends JpaRepository<ServiceRequestModel, Long> {
  @Query(
      """
      select request from ServiceRequestModel request
      join fetch request.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      where request.token = :token
      """)
  Optional<ServiceRequestModel> findByToken(String token);

  @Query(
      """
      select distinct request from ServiceRequestModel request
      join fetch request.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      join fetch request.items item
      join fetch item.days
      where request.token = :token and client.id = :clientId
      """)
  Optional<ServiceRequestModel> findByTokenAndClientId(String token, Long clientId);

  @Query(
      """
      select distinct request from ServiceRequestModel request
      join fetch request.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      join fetch request.items item
      join fetch item.days
      where request.token = :token and driver.id = :driverId
      """)
  Optional<ServiceRequestModel> findByTokenAndDriverId(String token, Long driverId);

  @Query(
      value =
          """
          select request from ServiceRequestModel request
          join fetch request.clientDriver link
          join fetch link.client client
          join fetch client.user
          join fetch link.driver driver
          join fetch driver.user
          where client.id = :clientId and request.status in :statuses
          order by request.createdAt desc, request.id desc
          """,
      countQuery =
          """
          select count(request) from ServiceRequestModel request
          where request.clientDriver.client.id = :clientId and request.status in :statuses
          """)
  Page<ServiceRequestModel> findPageByClientIdAndStatusIn(
      Long clientId, Collection<ServiceRequestStatus> statuses, Pageable pageable);

  @Query(
      value =
          """
          select request from ServiceRequestModel request
          join fetch request.clientDriver link
          join fetch link.client client
          join fetch client.user
          join fetch link.driver driver
          join fetch driver.user
          where client.id = :clientId and request.status in :statuses
            and case when request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.CONVERTED
              and exists (
              select 1 from ProposalModel proposal, ContractModel contract
              where proposal.serviceRequest = request
                and contract.id = proposal.resultingContractId
                and contract.status = br.com.vanep.contract.enums.ContractStatus.AWAITING_SIGNATURES
            ) then true else false end = :awaitingSignature
          order by request.createdAt desc, request.id desc
          """,
      countQuery =
          """
          select count(request) from ServiceRequestModel request
          where request.clientDriver.client.id = :clientId and request.status in :statuses
            and case when request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.CONVERTED
              and exists (
              select 1 from ProposalModel proposal, ContractModel contract
              where proposal.serviceRequest = request
                and contract.id = proposal.resultingContractId
                and contract.status = br.com.vanep.contract.enums.ContractStatus.AWAITING_SIGNATURES
            ) then true else false end = :awaitingSignature
          """)
  Page<ServiceRequestModel> findPageByClientIdAndStatusInAndAwaitingSignature(
      Long clientId,
      Collection<ServiceRequestStatus> statuses,
      boolean awaitingSignature,
      Pageable pageable);

  @Query(
      value =
          """
          select request from ServiceRequestModel request
          join fetch request.clientDriver link
          join fetch link.client client
          join fetch client.user
          join fetch link.driver driver
          join fetch driver.user
          where driver.id = :driverId and request.status in :statuses
          order by request.createdAt desc, request.id desc
          """,
      countQuery =
          """
          select count(request) from ServiceRequestModel request
          where request.clientDriver.driver.id = :driverId and request.status in :statuses
          """)
  Page<ServiceRequestModel> findPageByDriverIdAndStatusIn(
      Long driverId, Collection<ServiceRequestStatus> statuses, Pageable pageable);

  @Query(
      value =
          """
          select request from ServiceRequestModel request
          join fetch request.clientDriver link
          join fetch link.client client
          join fetch client.user
          join fetch link.driver driver
          join fetch driver.user
          where client.id = :clientId and driver.id = :driverId and request.status in :statuses
          order by request.createdAt desc, request.id desc
          """,
      countQuery =
          """
          select count(request) from ServiceRequestModel request
          where request.clientDriver.client.id = :clientId
            and request.clientDriver.driver.id = :driverId and request.status in :statuses
          """)
  Page<ServiceRequestModel> findPageByPairAndStatusIn(
      Long clientId, Long driverId, Collection<ServiceRequestStatus> statuses, Pageable pageable);

  @Query(
      """
      select distinct request from ServiceRequestModel request
      join fetch request.items item
      join fetch item.days
      where request.id in :ids
      """)
  List<ServiceRequestModel> findWithItemsByIdIn(Collection<Long> ids);

  @Query(
      """
      select count(request) from ServiceRequestModel request
      where request.clientDriver.client.id = :clientId and request.status in :statuses
      """)
  long countByClientIdAndStatusIn(Long clientId, Collection<ServiceRequestStatus> statuses);

  @Query(
      """
      select request from ServiceRequestModel request
      where request.clientDriver.id = :clientDriverId and request.status in :statuses
      """)
  Optional<ServiceRequestModel> findByClientDriverIdAndStatusIn(
      Long clientDriverId, Collection<ServiceRequestStatus> statuses);

  @Query(
      """
      select request.id from ServiceRequestModel request
      where request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.OPEN
        and request.expiresAt <= :now
      order by request.expiresAt, request.id
      """)
  List<Long> findOverdueOpenIds(Instant now, Limit limit);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ServiceRequestModel request
      set request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.EXPIRED,
        request.updatedAt = instant
      where request.id = :id
        and request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.OPEN
        and request.expiresAt <= :now
      """)
  int expire(Long id, Instant now);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ServiceRequestModel request
      set request.status = :to, request.updatedAt = instant
      where request.id = :id and request.status in :from
      """)
  int updateStatus(Long id, Collection<ServiceRequestStatus> from, ServiceRequestStatus to);

  // Opening is not part of the negotiation, so it leaves updatedAt alone.
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ServiceRequestModel request
      set request.openedAt = :now
      where request.id = :id and request.openedAt is null
      """)
  int recordFirstOpening(Long id, Instant now);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ServiceRequestModel request
      set request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.ANSWERED,
        request.updatedAt = instant
      where request.id = :id
        and (request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.ANSWERED
          or (request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.OPEN
            and request.expiresAt > :now))
      """)
  int answer(Long id, Instant now);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ServiceRequestModel request
      set request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.OPEN,
        request.expiresAt = :expiresAt, request.updatedAt = instant
      where request.id = :id
        and request.status = br.com.vanep.servicerequest.enums.ServiceRequestStatus.ANSWERED
      """)
  int reopen(Long id, Instant expiresAt);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ServiceRequestModel request
      set request.status = :to, request.declineReason = :declineReason,
        request.declineNote = :declineNote, request.updatedAt = instant
      where request.id = :id and request.status in :from
      """)
  int updateStatusWithDeclineReason(
      Long id,
      Collection<ServiceRequestStatus> from,
      ServiceRequestStatus to,
      ServiceRequestDeclineReason declineReason,
      @Nullable String declineNote);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ServiceRequestModel request
      set request.status = :to, request.withdrawalReason = :withdrawalReason,
        request.updatedAt = instant
      where request.id = :id and request.status in :from
      """)
  int updateStatusWithWithdrawalReason(
      Long id,
      Collection<ServiceRequestStatus> from,
      ServiceRequestStatus to,
      ServiceRequestWithdrawalReason withdrawalReason);

  @Query(
      """
      select distinct request from ServiceRequestModel request
      join fetch request.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      join fetch request.items item
      join fetch item.days
      where request.status in :statuses
        and link.id <> :excludedLinkId
        and request.desiredStartDate <= :endsOn
        and exists (
          select candidateItem.id from ServiceRequestItemModel candidateItem
          where candidateItem.serviceRequest = request
            and candidateItem.dependentId in :dependentIds)
      order by request.id
      """)
  List<ServiceRequestModel> findCompetingOpenRequests(
      Collection<ServiceRequestStatus> statuses,
      Long excludedLinkId,
      LocalDate endsOn,
      Collection<Long> dependentIds);

  boolean existsByWithdrawalReasonIsNotNull();
}
