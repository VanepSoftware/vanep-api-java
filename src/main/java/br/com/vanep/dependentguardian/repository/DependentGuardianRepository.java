package br.com.vanep.dependentguardian.repository;

import br.com.vanep.dependentguardian.model.DependentGuardianModel;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DependentGuardianRepository extends JpaRepository<DependentGuardianModel, Long> {

  Optional<DependentGuardianModel> findByDependentId(Long dependentId);

  Optional<DependentGuardianModel> findByCode(String code);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select guardian from DependentGuardianModel guardian where guardian.code = :code")
  Optional<DependentGuardianModel> lockByCode(@Param("code") String code);

  @Query(
      """
      select guardian from DependentGuardianModel guardian
      where guardian.dependentId = :dependentId and guardian.clientId = :clientId
        and guardian.status = br.com.vanep.dependentguardian.enums.DependentGuardianStatus.ACTIVE
      """)
  Optional<DependentGuardianModel> findActive(
      @Param("dependentId") Long dependentId, @Param("clientId") Long clientId);

  // The owner's name comes in the same row, so a list never loads each owner's EAGER user.
  @Query(
      """
      select guardian as guardian, ownerUser.name as ownerName
      from DependentGuardianModel guardian, DependentModel dependent, ClientModel owner
      join owner.user ownerUser
      where dependent.id = guardian.dependentId and owner.id = dependent.clientId
        and guardian.clientId = :clientId
        and guardian.status = br.com.vanep.dependentguardian.enums.DependentGuardianStatus.ACTIVE
      order by dependent.name
      """)
  List<SharedDependentRow> findActiveSharedWith(@Param("clientId") Long clientId);

  @Query(
      """
      select dependent.token as dependentToken, account.name as name, account.phone as phone
      from DependentModel dependent, ClientModel owner
      join owner.user account
      where owner.id = dependent.clientId and dependent.token in :tokens
      """)
  List<GuardianContactRow> findOwnerContacts(@Param("tokens") Collection<String> tokens);

  @Query(
      """
      select dependent.token as dependentToken, account.name as name, account.phone as phone
      from DependentGuardianModel guardian, DependentModel dependent, ClientModel secondary
      join secondary.user account
      where dependent.id = guardian.dependentId and secondary.id = guardian.clientId
        and guardian.status = br.com.vanep.dependentguardian.enums.DependentGuardianStatus.ACTIVE
        and dependent.token in :tokens
      """)
  List<GuardianContactRow> findSecondaryContacts(@Param("tokens") Collection<String> tokens);

  interface GuardianContactRow {
    String getDependentToken();

    String getName();

    @Nullable String getPhone();
  }

  interface SharedDependentRow {
    DependentGuardianModel getGuardian();

    String getOwnerName();
  }
}
