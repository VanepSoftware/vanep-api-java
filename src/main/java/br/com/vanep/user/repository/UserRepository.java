package br.com.vanep.user.repository;

import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<UserModel, Long> {

  Optional<UserModel> findByEmail(String email);

  Optional<UserModel> findFirstByEmailIgnoreCase(String email);

  Optional<UserModel> findByToken(String token);

  boolean existsByEmail(String email);

  boolean existsByEmailIgnoreCase(String email);

  boolean existsByDocument(String document);

  boolean existsByPhone(String phone);

  List<UserModel> findByTypeAndRoleIdIsNull(UserType type);

  // Admin accounts are never listed. The text is a lower-cased LIKE pattern for name and e-mail;
  // the document only matches a whole CPF.
  @Query(
      value =
          """
      select user from UserModel user
      where user.type <> br.com.vanep.user.enums.UserType.ADMIN
        and (:type is null or user.type = :type)
        and (:text is null
             or lower(user.name) like :text escape '\\'
             or lower(user.email) like :text escape '\\'
             or user.document = :document)
      """,
      countQuery =
          """
          select count(user) from UserModel user
          where user.type <> br.com.vanep.user.enums.UserType.ADMIN
            and (:type is null or user.type = :type)
            and (:text is null
                 or lower(user.name) like :text escape '\\'
                 or lower(user.email) like :text escape '\\'
                 or user.document = :document)
          """)
  Page<UserModel> search(
      @Param("type") @Nullable UserType type,
      @Param("text") @Nullable String text,
      @Param("document") @Nullable String document,
      Pageable pageable);

  @Modifying(flushAutomatically = true)
  @Query(
      value =
          "UPDATE users SET password = :upgraded"
              + " WHERE email = :email AND password = :current AND deleted_at IS NULL",
      nativeQuery = true)
  int upgradePasswordIfCurrent(
      @Param("email") String email,
      @Param("current") @Nullable String current,
      @Param("upgraded") String upgraded);
}
