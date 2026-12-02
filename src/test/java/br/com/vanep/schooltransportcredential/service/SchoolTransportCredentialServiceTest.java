package br.com.vanep.schooltransportcredential.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driverdocument.enums.DriverDocumentType;
import br.com.vanep.schooltransportcredential.SchoolTransportCredentialFixtures;
import br.com.vanep.schooltransportcredential.dto.DriverVehicleDTO;
import br.com.vanep.schooltransportcredential.dto.SchoolTransportCredentialsDTO;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.shared.document.enums.DocumentStatus;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import br.com.vanep.vehicledocument.enums.VehicleDocumentType;
import br.com.vanep.vehicledocument.repository.VehicleDocumentRepository;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class SchoolTransportCredentialServiceTest {

  private static final LocalDate TODAY = LocalDate.now();

  @Autowired private ApplicationContext context;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private SchoolTransportCredentialService service;
  @Autowired private VehicleRepository vehicles;
  @Autowired private VehicleDocumentRepository vehicleDocuments;

  private SchoolTransportCredentialFixtures fixtures;
  private DriverModel driver;
  private VehicleModel van;

  @BeforeEach
  void setUp() {
    fixtures = new SchoolTransportCredentialFixtures(context);
    driver = fixtures.createDriver("dono@vanep.com", "12345678909");
    van = fixtures.createVehicle(driver, "ABC1D23");
    fixtures.approveTheDriversDocuments(driver, "01234567890");
    fixtures.approveTheVansDocuments(van);
  }

  @Test
  void theDriverAndTheVanWithEverythingApprovedAreQualified() {
    assertThat(service.findCredentials(driver.getId(), van.getId(), TODAY).failed()).isEmpty();
  }

  @Test
  void readsTheCredentialsInThreeStatementsWhateverTheNumberOfDocuments() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    long withFew =
        counter.countStatements(() -> service.findCredentials(driver.getId(), van.getId(), TODAY));

    for (int index = 0; index < 4; index++) {
      fixtures.createVehicleDocument(
          van, VehicleDocumentType.VEHICLE_INSPECTION, "VIST-" + index, DocumentStatus.APPROVED);
      fixtures.createDriverDocument(
          driver,
          DriverDocumentType.MUNICIPAL_AUTHORIZATION,
          "AUT-" + index,
          DocumentStatus.PENDING);
    }
    long withMany =
        counter.countStatements(() -> service.findCredentials(driver.getId(), van.getId(), TODAY));

    assertThat(withFew).isEqualTo(3);
    assertThat(withMany).isEqualTo(3);
  }

  @Test
  void aBatchAnswersEveryDriverAndVanInTheSameThreeStatements() {
    VehicleModel vanWithoutDocuments = fixtures.createVehicle(driver, "XYZ9K87");
    DriverModel other = fixtures.createDriver("outro@vanep.com", "15350946056");
    VehicleModel otherVan = fixtures.createVehicle(other, "QWE4R56");
    fixtures.approveTheDriversDocuments(other, "09876543210");
    fixtures.approveTheVansDocuments(otherVan);
    DriverVehicleDTO qualified = new DriverVehicleDTO(driver.getId(), van.getId());
    DriverVehicleDTO undocumented =
        new DriverVehicleDTO(driver.getId(), vanWithoutDocuments.getId());
    DriverVehicleDTO otherQualified = new DriverVehicleDTO(other.getId(), otherVan.getId());
    DriverVehicleDTO notTheirs = new DriverVehicleDTO(other.getId(), van.getId());
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    Map<DriverVehicleDTO, SchoolTransportCredentialsDTO> found = new HashMap<>();

    long statements =
        counter.countStatements(
            () ->
                found.putAll(
                    service.findCredentials(
                        List.of(qualified, undocumented, otherQualified, notTheirs), TODAY)));

    assertThat(statements).isEqualTo(3);
    assertThat(found.get(qualified).satisfied()).isTrue();
    assertThat(found.get(otherQualified).satisfied()).isTrue();
    assertThat(found.get(undocumented).failed())
        .containsExactlyInAnyOrder(
            CredentialRequirement.VEHICLE_REGISTRATION,
            CredentialRequirement.VEHICLE_INSPECTION,
            CredentialRequirement.SCHOOL_VEHICLE_AUTHORIZATION);
    assertThat(found.get(notTheirs).failed())
        .containsExactlyInAnyOrder(
            CredentialRequirement.VEHICLE_REGISTRATION,
            CredentialRequirement.VEHICLE_INSPECTION,
            CredentialRequirement.SCHOOL_VEHICLE_AUTHORIZATION);
  }

  @Test
  void anEmptyBatchReadsNothing() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);

    assertThat(counter.countStatements(() -> service.findCredentials(List.of(), TODAY))).isZero();
  }

  @Test
  void theDocumentsOfAnotherVanDoNotCount() {
    VehicleModel vanWithoutDocuments = fixtures.createVehicle(driver, "XYZ9K87");

    assertThat(service.findCredentials(driver.getId(), vanWithoutDocuments.getId(), TODAY).failed())
        .containsExactlyInAnyOrder(
            CredentialRequirement.VEHICLE_REGISTRATION,
            CredentialRequirement.VEHICLE_INSPECTION,
            CredentialRequirement.SCHOOL_VEHICLE_AUTHORIZATION);
  }

  @Test
  void theVanOfAnotherDriverFailsEveryVehicleRequirement() {
    DriverModel other = fixtures.createDriver("outro@vanep.com", "15350946056");
    fixtures.approveTheDriversDocuments(other, "09876543210");

    assertThat(service.findCredentials(other.getId(), van.getId(), TODAY).failed())
        .containsExactlyInAnyOrder(
            CredentialRequirement.VEHICLE_REGISTRATION,
            CredentialRequirement.VEHICLE_INSPECTION,
            CredentialRequirement.SCHOOL_VEHICLE_AUTHORIZATION);
  }

  @Test
  void anInactiveVanIsNeverQualified() {
    van.setActive(false);
    vehicles.save(van);

    assertThat(service.findCredentials(driver.getId(), van.getId(), TODAY).failed())
        .contains(CredentialRequirement.VEHICLE_REGISTRATION);
  }

  @Test
  void aPendingRenewalOfTheInspectionKeepsTheApprovedOneCounting() {
    fixtures.createVehicleDocument(
        van, VehicleDocumentType.VEHICLE_INSPECTION, null, DocumentStatus.PENDING);

    assertThat(service.findCredentials(driver.getId(), van.getId(), TODAY).failed()).isEmpty();
  }

  @Test
  void aSupersededApprovalNoLongerCounts() {
    vehicleDocuments
        .findByVehicleIdAndDocumentTypeAndSupersededAtIsNull(
            van.getId(), VehicleDocumentType.VEHICLE_INSPECTION)
        .forEach(
            inspection -> {
              inspection.setSupersededAt(Instant.now());
              vehicleDocuments.save(inspection);
            });

    assertThat(service.findCredentials(driver.getId(), van.getId(), TODAY).failed())
        .contains(CredentialRequirement.VEHICLE_INSPECTION);
  }
}
