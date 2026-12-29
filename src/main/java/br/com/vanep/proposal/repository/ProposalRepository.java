package br.com.vanep.proposal.repository;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.proposal.enums.ProposalDeclineReason;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.model.ProposalModel;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ProposalRepository extends JpaRepository<ProposalModel, Long> {
  // Intentionally does not join serviceRequest: renewal proposals have none.
  @Query(
      """
      select proposal from ProposalModel proposal
      join fetch proposal.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      where proposal.token = :token
      """)
  Optional<ProposalModel> findByToken(String token);

  @Query(
      """
      select distinct proposal from ProposalModel proposal
      join fetch proposal.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      join fetch proposal.serviceRequest
      join fetch proposal.items item
      join fetch item.schedule schedule
      left join fetch schedule.slots
      where proposal.token = :token and client.id = :clientId
      """)
  Optional<ProposalModel> findByTokenAndClientId(String token, Long clientId);

  @Query(
      """
      select distinct proposal from ProposalModel proposal
      join fetch proposal.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      join fetch proposal.serviceRequest
      join fetch proposal.items item
      join fetch item.schedule schedule
      left join fetch schedule.slots
      where proposal.token = :token and driver.id = :driverId
      """)
  Optional<ProposalModel> findByTokenAndDriverId(String token, Long driverId);

  @Query(
      """
      select proposal.clientDriver.driver.user.token from ProposalModel proposal
      where proposal.token = :token
      """)
  Optional<String> findDriverUidByToken(String token);

  @Query(
      """
      select distinct proposal from ProposalModel proposal
      join fetch proposal.items item
      join fetch item.schedule schedule
      left join fetch schedule.slots
      where proposal.serviceRequest.id = :serviceRequestId
      order by proposal.version
      """)
  List<ProposalModel> findChainByServiceRequestId(Long serviceRequestId);

  Optional<ProposalModel> findTopByServiceRequestIdOrderByVersionDesc(Long serviceRequestId);

  @Query(
      """
      select proposal.id as id, proposal.serviceRequest.id as serviceRequestId,
        proposal.token as token,
        proposal.clientDriver.driver.id as driverId, proposal.vehicleId as vehicleId,
        proposal.version as version, proposal.status as status,
        proposal.totalAmount as totalAmount, proposal.installments as installments,
        proposal.validUntil as validUntil, proposal.startsOn as startsOn,
        (select max(answered.answeredAt) from ProposalAdjustmentModel answered
          where answered.proposalId = proposal.id) as keptAt,
        contract.token as contractToken, contract.status as contractStatus,
        document.cancelReason as contractCancelReason
      from ProposalModel proposal
      left join ContractModel contract on contract.id = proposal.resultingContractId
      left join ContractDocumentModel document on document.contractId = contract.id
      where proposal.serviceRequest.id in :serviceRequestIds
        and proposal.status in (br.com.vanep.proposal.enums.ProposalStatus.SENT,
          br.com.vanep.proposal.enums.ProposalStatus.ACCEPTED)
      """)
  List<CurrentProposalRow> findCurrentByServiceRequestIdIn(Collection<Long> serviceRequestIds);

  interface CurrentProposalRow {
    Long getId();

    Long getServiceRequestId();

    String getToken();

    Long getDriverId();

    Long getVehicleId();

    Integer getVersion();

    ProposalStatus getStatus();

    BigDecimal getTotalAmount();

    Integer getInstallments();

    Instant getValidUntil();

    LocalDate getStartsOn();

    @Nullable Instant getKeptAt();

    @Nullable String getContractToken();

    @Nullable ContractStatus getContractStatus();

    @Nullable ContractCancelReason getContractCancelReason();
  }

  @Query(
      """
      select proposal from ProposalModel proposal
      where proposal.clientDriver.id = :clientDriverId and proposal.status = :status
      """)
  Optional<ProposalModel> findByClientDriverIdAndStatus(Long clientDriverId, ProposalStatus status);

  @Query(
      """
      select proposal.id from ProposalModel proposal
      where proposal.status = br.com.vanep.proposal.enums.ProposalStatus.SENT
        and proposal.validUntil <= :now
      order by proposal.validUntil, proposal.id
      """)
  List<Long> findOverdueSentIds(Instant now, Limit limit);

  @Modifying
  @Query(
      """
      update ProposalModel proposal
      set proposal.status = :to, proposal.updatedAt = instant
      where proposal.id = :id and proposal.status = :from
      """)
  int updateStatus(Long id, ProposalStatus from, ProposalStatus to);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ProposalModel proposal
      set proposal.status = br.com.vanep.proposal.enums.ProposalStatus.ACCEPTED,
        proposal.acceptedAt = :now, proposal.updatedAt = instant
      where proposal.id = :id
        and proposal.status = br.com.vanep.proposal.enums.ProposalStatus.SENT
        and proposal.validUntil > :now
      """)
  int accept(Long id, Instant now);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ProposalModel proposal
      set proposal.resultingContractId = :contractId, proposal.updatedAt = instant
      where proposal.id = :id
        and proposal.status = br.com.vanep.proposal.enums.ProposalStatus.ACCEPTED
        and proposal.resultingContractId is null
      """)
  int recordResultingContract(Long id, Long contractId);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ProposalModel proposal
      set proposal.status = br.com.vanep.proposal.enums.ProposalStatus.DECLINED,
        proposal.declineReason = :declineReason, proposal.declineNote = :declineNote,
        proposal.updatedAt = instant
      where proposal.id = :id
        and proposal.status = br.com.vanep.proposal.enums.ProposalStatus.SENT
      """)
  int decline(Long id, ProposalDeclineReason declineReason, @Nullable String declineNote);

  // Holds the row until commit, so a new version and an adjustment of the same proposal queue up.
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ProposalModel proposal
      set proposal.updatedAt = instant
      where proposal.id = :id
        and proposal.status = br.com.vanep.proposal.enums.ProposalStatus.SENT
      """)
  int touchSent(Long id);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ProposalModel proposal
      set proposal.validUntil = :until, proposal.updatedAt = instant
      where proposal.id = :id
        and proposal.status = br.com.vanep.proposal.enums.ProposalStatus.SENT
        and proposal.validUntil < :until
      """)
  int extendValidUntil(Long id, Instant until);
}
