package br.com.vanep.contract.repository;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
      "select contract.clientDriver.token from ContractModel contract where contract.token = :token")
  Optional<String> findClientDriverTokenByToken(String token);

  @Query(
      value =
          """
          select contract from ContractModel contract
          join fetch contract.clientDriver link
          join fetch link.client client
          join fetch client.user
          join fetch link.driver driver
          join fetch driver.user
          """,
      countQuery = "select count(contract) from ContractModel contract")
  Page<ContractModel> findPage(Pageable pageable);

  @Query(
      value =
          """
          select contract from ContractModel contract
          join fetch contract.clientDriver link
          join fetch link.client client
          join fetch client.user
          join fetch link.driver driver
          join fetch driver.user
          join ContractDocumentModel document on document.contractId = contract.id
          where document.status = :documentStatus
          """,
      countQuery =
          """
          select count(contract) from ContractModel contract
          join ContractDocumentModel document on document.contractId = contract.id
          where document.status = :documentStatus
          """)
  Page<ContractModel> findPageByDocumentStatus(
      @Param("documentStatus") ContractDocumentStatus documentStatus, Pageable pageable);

  @Query(
      value = "SELECT count(*) > 0 FROM contract WHERE token = :token AND deleted_at IS NOT NULL",
      nativeQuery = true)
  boolean existsDeletedByToken(@Param("token") String token);

  boolean existsByVehicleIdAndStatusIn(Long vehicleId, Collection<ContractStatus> statuses);

  // vehicle_id is not updatable through the entity: a contract's van is only ever filled in.
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update ContractModel contract set contract.vehicleId = :vehicleId"
          + " where contract.id = :id and contract.vehicleId is null")
  int fillVehicle(@Param("id") Long id, @Param("vehicleId") Long vehicleId);

  @Query(
      """
      select contract from ContractModel contract join contract.items item
      where item.token = :itemToken
        and contract.clientDriver.driver.id = :driverId
        and contract.status in :statuses
      """)
  Optional<ContractModel> findByItemTokenAndDriverIdAndStatusIn(
      @Param("itemToken") String itemToken,
      @Param("driverId") Long driverId,
      @Param("statuses") Collection<ContractStatus> statuses);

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
}
