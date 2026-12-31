package br.com.vanep.contract.repository;

import br.com.vanep.contract.dto.ClientContractStatusDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContractRepository extends JpaRepository<ContractModel, Long> {
  @Query(
      """
      select contract from ContractModel contract
      join fetch contract.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      where contract.token = :token
      """)
  Optional<ContractModel> findByToken(String token);

  @Query(
      """
      select contract from ContractModel contract
      join fetch contract.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      where link.id = :clientDriverId
      order by contract.startsOn desc, contract.id desc
      """)
  List<ContractModel> findByClientDriverId(Long clientDriverId);

  @Query(
      """
      select contract from ContractModel contract
      join fetch contract.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      where client.id = :clientId
      order by contract.startsOn desc, contract.id desc
      """)
  List<ContractModel> findByClientId(Long clientId);

  @Query(
      """
      select contract from ContractModel contract
      where contract.clientDriver.id = :clientDriverId
        and contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
      """)
  Optional<ContractModel> findActiveByClientDriverId(Long clientDriverId);

  @Query(
      """
      select contract.status from ContractModel contract
      where contract.clientDriver.id = :clientDriverId
      """)
  List<ContractStatus> findStatusesByClientDriverId(Long clientDriverId);

  @Query(
      """
      select distinct new br.com.vanep.contract.dto.ClientContractStatusDTO(
        client.id, contract.status)
      from ContractModel contract
      join contract.clientDriver link
      join link.client client
      where client.id in :clientIds
      """)
  List<ClientContractStatusDTO> findStatusesByClientIdIn(Collection<Long> clientIds);

  @Query(
      "select contract.clientDriver.token from ContractModel contract where contract.token = :token")
  Optional<String> findClientDriverTokenByToken(String token);

  @Query(
      """
      select contract.clientDriver.driver.user.token from ContractModel contract
      where contract.token = :token
      """)
  Optional<String> findDriverUidByToken(String token);

  // The entity never writes this column, so saving a stale contract cannot undo it.
  @Modifying
  @Query(
      "update ContractModel contract set contract.digitalSignature = true where contract.id = :id")
  int markDigitalSignature(Long id);

  @Query(
      value = "SELECT count(*) > 0 FROM contract WHERE token = :token AND deleted_at IS NOT NULL",
      nativeQuery = true)
  boolean existsDeletedByToken(@Param("token") String token);

  boolean existsByVehicleIdAndStatusIn(Long vehicleId, Collection<ContractStatus> statuses);

  @Query(
      value =
          """
          SELECT count(*) > 0 FROM contract deleted
          JOIN contract active ON active.client_driver_id = deleted.client_driver_id
          WHERE deleted.token = :token
            AND deleted.deleted_at IS NOT NULL
            AND deleted.status = 'ACTIVE'
            AND active.deleted_at IS NULL
            AND active.status = 'ACTIVE'
          """,
      nativeQuery = true)
  boolean existsActiveConflictForRestore(@Param("token") String token);

  // Native, so it also finds removed contracts: the proposals that generated them outlive them.
  @Query(value = "SELECT id, token FROM contract WHERE id IN (:ids)", nativeQuery = true)
  List<IdAndToken> findTokensByIdIn(@Param("ids") Collection<Long> ids);

  interface IdAndToken {
    Long getId();

    String getToken();
  }

  @Modifying
  @Query(value = "UPDATE contract SET deleted_at = NULL WHERE token = :token", nativeQuery = true)
  int restoreByToken(@Param("token") String token);

  @Query(
      """
      select distinct contract from ContractModel contract
      join fetch contract.clientDriver link
      join fetch link.client client
      join fetch client.user
      join fetch link.driver driver
      join fetch driver.user
      join fetch contract.items item
      join fetch item.schedule schedule
      left join fetch schedule.slots
      where contract.status = br.com.vanep.contract.enums.ContractStatus.AWAITING_SIGNATURES
        and contract.id <> :excludedContractId
        and link.id <> :excludedLinkId
        and contract.startsOn <= :endsOn
        and contract.endsOn >= :startsOn
        and exists (
          select candidateItem.id from ContractItemModel candidateItem
          where candidateItem.contract = contract
            and candidateItem.dependentId in :dependentIds)
      order by contract.id
      """)
  List<ContractModel> findCompetingAwaitingSignatureContracts(
      Long excludedContractId,
      Long excludedLinkId,
      LocalDate startsOn,
      LocalDate endsOn,
      Collection<Long> dependentIds);

  @Query(
      """
      select contract.token from ContractModel contract
      where contract.status in (
          br.com.vanep.contract.enums.ContractStatus.ACTIVE,
          br.com.vanep.contract.enums.ContractStatus.SUSPENDED)
        and contract.endsOn < :today
      order by contract.endsOn, contract.id
      """)
  List<String> findDueToEndTokens(LocalDate today, Limit limit);

  @Query(
      """
      select contract.token from ContractModel contract
      where contract.status = br.com.vanep.contract.enums.ContractStatus.SIGNED
        and contract.startsOn <= :today
      order by contract.startsOn, contract.id
      """)
  List<String> findDueToActivateTokens(LocalDate today, Limit limit);
}
