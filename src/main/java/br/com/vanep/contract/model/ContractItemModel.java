package br.com.vanep.contract.model;

import br.com.vanep.schedule.model.ScheduleModel;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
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
@Table(name = "contract_item")
@SoftDelete(columnName = "deleted_at", strategy = SoftDeleteType.TIMESTAMP)
@Getter
@Setter
public class ContractItemModel {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = 32)
  private String token;

  @ManyToOne(fetch = FetchType.EAGER, optional = false)
  @JoinColumn(name = "contract_id", nullable = false)
  private ContractModel contract;

  // Plain ids, not associations: Hibernate hides a soft-deleted row in every join, which would
  // hide the item of a contract that outlives its dependent, school or city.
  @Column(name = "dependent_id", nullable = false, updatable = false)
  private Long dependentId;

  @Column(name = "school_id", nullable = false, updatable = false)
  private Long schoolId;

  @Column(name = "pickup_city_id", nullable = false, updatable = false)
  private Long pickupCityId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, updatable = false, columnDefinition = "jsonb")
  private Snapshot snapshot;

  @Column(name = "pickup_zip_code", length = 8)
  private @Nullable String pickupZipCode;

  @Column(name = "pickup_street", nullable = false)
  private String pickupStreet;

  @Column(name = "pickup_number", length = 16)
  private @Nullable String pickupNumber;

  @Column(name = "pickup_complement", length = 128)
  private @Nullable String pickupComplement;

  @Column(name = "pickup_neighborhood", length = 128)
  private @Nullable String pickupNeighborhood;

  @Column(name = "pickup_google_place_id")
  private @Nullable String pickupGooglePlaceId;

  @OneToOne(fetch = FetchType.EAGER, optional = false, cascade = CascadeType.ALL)
  @JoinColumn(name = "schedule_id", nullable = false)
  private ScheduleModel schedule;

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

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Snapshot(int version, Dependent dependent, School school, Pickup pickup) {
    public static final int CURRENT_VERSION = 1;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Dependent(String name, LocalDate birthDate) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record School(String name) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Pickup(String cityName, String stateUf) {}
  }
}
