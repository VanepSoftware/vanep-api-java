package br.com.vanep.address.repository;

import br.com.vanep.address.model.AddressModel;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AddressRepository extends JpaRepository<AddressModel, Long> {

  Optional<AddressModel> findByToken(String token);

  @Query(
      """
      select address from AddressModel address
      join fetch address.city city
      join fetch city.state state
      join fetch state.country
      where address.id in :ids
      """)
  List<AddressModel> findWithCityByIdIn(Collection<Long> ids);
}
