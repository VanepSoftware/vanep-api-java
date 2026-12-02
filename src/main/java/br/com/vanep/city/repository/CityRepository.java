package br.com.vanep.city.repository;

import br.com.vanep.city.model.CityModel;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CityRepository extends JpaRepository<CityModel, Long> {
  Optional<CityModel> findByToken(String token);

  Optional<CityModel> findFirstByNameIgnoreCase(String name);

  List<CityModel> findByStateId(Long stateId);

  Page<CityModel> findByStateIdAndActiveTrue(Long stateId, Pageable pageable);

  Page<CityModel> findByStateIdAndActiveTrueAndNormalizedNameContaining(
      Long stateId, String normalizedName, Pageable pageable);

  Optional<CityModel> findByStateIdAndNormalizedName(Long stateId, String normalizedName);

  Optional<CityModel> findByIbgeCode(String ibgeCode);

  boolean existsByNameIgnoreCaseAndStateId(String name, Long stateId);

  @Query("select c.ibgeCode from CityModel c")
  Set<String> findAllIbgeCodes();

  @Modifying
  @Query(value = "UPDATE city SET deleted_at = NULL WHERE token = :token", nativeQuery = true)
  int restoreByToken(@Param("token") String token);

  @Query(
      value = "SELECT count(*) > 0 FROM city WHERE token = :token AND deleted_at IS NOT NULL",
      nativeQuery = true)
  boolean existsDeletedByToken(@Param("token") String token);

  // Native, so it also finds removed cities: the contracts that name them outlive them.
  @Query(value = "SELECT id, token FROM city WHERE id IN (:ids)", nativeQuery = true)
  List<IdAndToken> findTokensByIdIn(@Param("ids") Collection<Long> ids);

  interface IdAndToken {
    Long getId();

    String getToken();
  }
}
