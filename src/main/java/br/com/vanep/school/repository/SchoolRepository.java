package br.com.vanep.school.repository;

import br.com.vanep.school.model.SchoolModel;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SchoolRepository extends JpaRepository<SchoolModel, Long> {
  Optional<SchoolModel> findByToken(String token);

  Optional<SchoolModel> findByGooglePlaceId(String googlePlaceId);

  boolean existsByName(String name);

  Optional<SchoolModel> findFirstByName(String name);

  @Query(
      """
      select school from SchoolModel school
      left join fetch school.city city
      left join fetch city.state state
      left join fetch state.country
      where school.id in :ids
      """)
  List<SchoolModel> findWithCityByIdIn(Collection<Long> ids);

  long countByAddressId(@Nullable Long addressId);

  long countByAddressIdAndIdNot(@Nullable Long addressId, Long id);

  // Two resolves completing the same school race here: only the first address is attached.
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update SchoolModel school
      set school.addressId = :addressId, school.updatedAt = instant
      where school.id = :schoolId and school.addressId is null
      """)
  int attachAddressWhenMissing(Long schoolId, Long addressId);

  @Modifying
  @Query(value = "UPDATE school SET deleted_at = NULL WHERE token = :token", nativeQuery = true)
  int restoreByToken(@Param("token") String token);

  @Query(
      value = "SELECT count(*) > 0 FROM school WHERE token = :token AND deleted_at IS NOT NULL",
      nativeQuery = true)
  boolean existsDeletedByToken(@Param("token") String token);

  // Native, so it also finds removed schools: the contracts that name them outlive them.
  @Query(value = "SELECT id, token FROM school WHERE id IN (:ids)", nativeQuery = true)
  List<IdAndToken> findTokensByIdIn(@Param("ids") Collection<Long> ids);

  interface IdAndToken {
    Long getId();

    String getToken();
  }

  @Query(
      """
      select school.id as id, school.addressId as addressId
      from SchoolModel school
      where school.id in :ids and school.addressId is not null
      """)
  List<IdAndAddressId> findAddressIdsByIdIn(Collection<Long> ids);

  interface IdAndAddressId {
    Long getId();

    @Nullable Long getAddressId();
  }
}
