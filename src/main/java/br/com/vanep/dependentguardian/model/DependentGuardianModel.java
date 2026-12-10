package br.com.vanep.dependentguardian.model;

import br.com.vanep.dependentguardian.enums.DependentGuardianStatus;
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
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.hibernate.annotations.UpdateTimestamp;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "dependent_guardian")
@SoftDelete(columnName = "deleted_at", strategy = SoftDeleteType.TIMESTAMP)
@Getter
@Setter
public class DependentGuardianModel {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = 32)
  private String token;

  @Column(name = "dependent_id", nullable = false)
  private Long dependentId;

  @Column(name = "client_id")
  private @Nullable Long clientId;

  @Column(nullable = false, length = 16)
  private String code;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 24)
  private DependentGuardianStatus status = DependentGuardianStatus.INVITED;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "can_edit_school_days", nullable = false)
  private boolean canEditSchoolDays;

  @Column(name = "can_edit_details", nullable = false)
  private boolean canEditDetails;

  @Column(name = "can_view_contract", nullable = false)
  private boolean canViewContract;

  @Column(name = "accepted_at")
  private @Nullable Instant acceptedAt;

  @Column(name = "approved_at")
  private @Nullable Instant approvedAt;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @PrePersist
  void onCreate() {
    if (token == null) {
      token = UUID.randomUUID().toString().replace("-", "").substring(0, 25);
    }
  }

  public boolean isActive() {
    return status == DependentGuardianStatus.ACTIVE;
  }
}
