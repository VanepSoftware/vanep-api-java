package br.com.vanep.auth.signup;

import br.com.vanep.auth.signup.model.SignupEmailCodeModel;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SignupEmailCodeRepository extends JpaRepository<SignupEmailCodeModel, Long> {

  long countByEmailAndCreatedAtAfter(String email, Instant since);

  Optional<SignupEmailCodeModel> findFirstByEmailAndCreatedAtAfterOrderByCreatedAtAsc(
      String email, Instant since);

  Optional<SignupEmailCodeModel> findFirstByEmailOrderByCreatedAtDesc(String email);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select c from SignupEmailCodeModel c where c.email = :email "
          + "and c.consumedAt is null and c.expiresAt > :now order by c.createdAt desc limit 1")
  Optional<SignupEmailCodeModel> lockLatestActive(
      @Param("email") String email, @Param("now") Instant now);

  @Modifying
  @Query(
      "update SignupEmailCodeModel c set c.consumedAt = :now "
          + "where c.email = :email and c.consumedAt is null")
  void consumeAllActive(@Param("email") String email, @Param("now") Instant now);

  @Modifying
  @Query("delete from SignupEmailCodeModel c where c.createdAt < :before")
  int deleteCreatedBefore(@Param("before") Instant before);
}
