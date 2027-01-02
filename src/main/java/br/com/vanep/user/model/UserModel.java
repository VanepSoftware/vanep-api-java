package br.com.vanep.user.model;

import br.com.vanep.user.enums.Gender;
import br.com.vanep.user.enums.UserType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.hibernate.annotations.UpdateTimestamp;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "users")
@SoftDelete(columnName = "deleted_at", strategy = SoftDeleteType.TIMESTAMP)
@Getter
@Setter
public class UserModel {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, unique = true, length = 32)
  private String token;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private UserType type;

  @Column(name = "country_id")
  private Long countryId;

  @Column(name = "address_id")
  private @Nullable Long addressId;

  @Column(nullable = false)
  private String name;

  @Column(nullable = false, unique = true)
  private String email;

  @Column(name = "pending_email")
  private @Nullable String pendingEmail;

  @Column(unique = true)
  private String username;

  @Column private @Nullable String password;

  @Column(nullable = false, unique = true, length = 64)
  private String document;

  @Column private @Nullable String phone;

  @Column(name = "birth_date")
  private LocalDate birthDate;

  @Enumerated(EnumType.STRING)
  @Column(length = 16)
  private Gender gender;

  @Column(nullable = false)
  private boolean verified = false;

  @Column(name = "terms_accepted_at")
  private Instant termsAcceptedAt;

  @Column(name = "last_name_change_at")
  private Instant lastNameChangeAt;

  @Column(name = "last_phone_change_at")
  private Instant lastPhoneChangeAt;

  @Column(name = "last_email_change_at")
  private Instant lastEmailChangeAt;

  @Column(name = "last_login_at")
  private Instant lastLoginAt;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  public void assignToken() {
    if (token == null || token.isBlank()) {
      token = UUID.randomUUID().toString().replace("-", "").substring(0, 25);
    }
  }

  public boolean hasPassword() {
    return password != null && !password.isBlank();
  }

  @PrePersist
  void onCreate() {
    assignToken();
  }
}
