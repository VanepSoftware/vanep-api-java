package br.com.vanep.driver.model;

import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.enums.DriverRejectionReason;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.user.model.UserModel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "driver")
@SoftDelete(columnName = "deleted_at", strategy = SoftDeleteType.TIMESTAMP)
@Getter
@Setter
public class DriverModel {
  public static final int DISPLAY_NAME_MAX = 255;

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, unique = true, length = 32)
  private String token;

  @OneToOne(fetch = FetchType.EAGER, optional = false)
  @JoinColumn(name = "user_id", nullable = false, unique = true)
  private UserModel user;

  @Column(name = "display_name", nullable = false, length = DISPLAY_NAME_MAX)
  private String displayName;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "photo_media_id")
  private MediaFileModel photo;

  @Column(precision = 3, scale = 2)
  private @Nullable BigDecimal rating;

  @Column private String bio;

  @Column private String cnpj;

  @Column(name = "experience_years")
  private Integer experienceYears;

  @Column(name = "work_start_time")
  private LocalTime workStartTime;

  @Column(name = "work_end_time")
  private LocalTime workEndTime;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "work_days", columnDefinition = "jsonb")
  private List<String> workDays;

  @Column(name = "wait_tolerance_minutes")
  private Integer waitToleranceMinutes;

  @Enumerated(EnumType.STRING)
  @Column(name = "approval_status", nullable = false, length = 16)
  private DriverApprovalStatus approvalStatus = DriverApprovalStatus.PENDING;

  @Column(name = "submitted_at")
  private Instant submittedAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "rejection_reason_code", length = 30)
  private @Nullable DriverRejectionReason rejectionReasonCode;

  @Column(name = "rejection_reason")
  private @Nullable String rejectionReason;

  @Column(name = "reviewed_at")
  private Instant reviewedAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "reviewed_by")
  private UserModel reviewedBy;

  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @Column(name = "is_available", nullable = false)
  private boolean available = false;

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
}
