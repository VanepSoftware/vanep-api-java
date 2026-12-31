package br.com.vanep.dependent.repository;

import br.com.vanep.dependent.model.DependentModel;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DependentRepository extends JpaRepository<DependentModel, Long> {

  Optional<DependentModel> findByToken(String token);

  // Native, so it also finds the owner of a removed dependent, who may restore it.
  @Query(
      value =
          """
          SELECT u.token FROM dependent
          JOIN client ON client.id = dependent.client_id
          JOIN users u ON u.id = client.user_id
          WHERE dependent.token = :token
          """,
      nativeQuery = true)
  Optional<String> findClientUserTokenByDependentToken(@Param("token") String token);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select dependent from DependentModel dependent where dependent.token = :token")
  Optional<DependentModel> lockByToken(@Param("token") String token);

  // Locked in id order, so two writers locking overlapping dependents wait instead of deadlocking.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      select dependent from DependentModel dependent
      where dependent.token in :tokens and dependent.clientId = :clientId
      order by dependent.id
      """)
  List<DependentModel> lockByTokenInAndClientId(
      @Param("tokens") Collection<String> tokens, @Param("clientId") Long clientId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      select dependent from DependentModel dependent
      where dependent.id in :ids
      order by dependent.id
      """)
  List<DependentModel> lockByIdIn(@Param("ids") Collection<Long> ids);

  List<DependentModel> findByClientId(Long clientId);

  List<DependentModel> findByClientIdInOrderById(Collection<Long> clientIds);

  List<DependentModel> findByTokenInAndClientId(Collection<String> tokens, Long clientId);

  @Query(
      value =
          """
          SELECT count(*) > 0 FROM service_request_item item
          JOIN service_request request ON request.id = item.service_request_id
          WHERE item.dependent_id = :dependentId AND request.status IN ('OPEN', 'ANSWERED')
          """,
      nativeQuery = true)
  boolean existsInOpenServiceRequest(@Param("dependentId") Long dependentId);

  @Query(
      value =
          """
          SELECT count(*) > 0 FROM contract_item item
          JOIN contract ON contract.id = item.contract_id
          WHERE item.dependent_id = :dependentId
            AND item.deleted_at IS NULL AND contract.deleted_at IS NULL
            AND contract.status IN ('AWAITING_SIGNATURES', 'SIGNED', 'ACTIVE', 'SUSPENDED')
          """,
      nativeQuery = true)
  boolean existsInOpenContract(@Param("dependentId") Long dependentId);

  // Native, so it also finds removed dependents: the requests that name them outlive them.
  @Query(value = "SELECT id, token FROM dependent WHERE id IN (:ids)", nativeQuery = true)
  List<IdAndToken> findTokensByIdIn(@Param("ids") Collection<Long> ids);

  interface IdAndToken {
    Long getId();

    String getToken();
  }

  @Query(
      """
      select dependent.id as id, dependent.addressId as addressId
      from DependentModel dependent
      where dependent.id in :ids and dependent.addressId is not null
      """)
  List<IdAndAddressId> findAddressIdsByIdIn(Collection<Long> ids);

  interface IdAndAddressId {
    Long getId();

    @Nullable Long getAddressId();
  }

  boolean existsByClientIdAndName(Long clientId, String name);

  boolean existsByDocument(String document);

  boolean existsByDocumentAndTokenNot(String document, String token);

  long countByAddressId(@Nullable Long addressId);

  long countByAddressIdAndIdNot(@Nullable Long addressId, Long id);

  @Modifying
  @Query(value = "UPDATE dependent SET deleted_at = NULL WHERE token = :token", nativeQuery = true)
  int restoreByToken(@Param("token") String token);

  @Query(
      value = "SELECT count(*) > 0 FROM dependent WHERE token = :token AND deleted_at IS NOT NULL",
      nativeQuery = true)
  boolean existsDeletedByToken(@Param("token") String token);
}
