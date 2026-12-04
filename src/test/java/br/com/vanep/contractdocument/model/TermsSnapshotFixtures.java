package br.com.vanep.contractdocument.model;

import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

public final class TermsSnapshotFixtures {

  public static final String CONTRACT_TOKEN = "k3j9x2m7q4w8z1c5v6b0n2p4r";
  public static final Instant ACCEPTED_AT = Instant.parse("2027-01-10T15:20:00Z");
  public static final Instant GENERATED_AT = Instant.parse("2027-01-10T15:20:01Z");

  private TermsSnapshotFixtures() {}

  public static TermsSnapshot oneDependent() {
    return snapshot(
        List.of(item("João Conceição", "Colégio São José")),
        terms(BigDecimal.ZERO, AdjustmentPolicy.NONE, CancellationPolicy.NOTICE_30_DAYS),
        driverCredentials(),
        "12345678000190");
  }

  public static TermsSnapshot twoDependentsWithFee() {
    return snapshot(
        List.of(item("João Conceição", "Colégio São José"), item("Ana Conceição", "Escola Árvore")),
        terms(
            new BigDecimal("150.00"),
            AdjustmentPolicy.IPCA_AT_RENEWAL,
            CancellationPolicy.NOTICE_30_DAYS_WITH_FEE),
        withMunicipalAuthorization(),
        null);
  }

  public static TermsSnapshot withPolicies(
      AdjustmentPolicy adjustment, CancellationPolicy cancellation) {
    return snapshot(
        List.of(item("João Conceição", "Colégio São José")),
        terms(BigDecimal.ZERO, adjustment, cancellation),
        driverCredentials(),
        null);
  }

  public static TermsSnapshot snapshot(
      List<TermsSnapshot.Item> items,
      TermsSnapshot.Terms terms,
      List<TermsSnapshot.Credential> credentials,
      String cnpj) {
    return new TermsSnapshot(
        TermsSnapshot.CURRENT_VERSION,
        CONTRACT_TOKEN,
        new TermsSnapshot.Client(
            "Maria Conceição",
            "52998224725",
            "maria@vanep.com.br",
            "61999990000",
            address("Rua das Acácias", "12", "Brasília", "DF")),
        new TermsSnapshot.Driver(
            "Carlos Ribeiro",
            "11144477735",
            cnpj,
            address("Rua dos Ipês", "300", "Brasília", "DF"),
            "D"),
        new TermsSnapshot.Vehicle("ABC1D23", "Mercedes-Benz", "Sprinter", 2022, "Branca", 15),
        credentials,
        items,
        terms,
        new TermsSnapshot.Proposal("proposal-token", 2, ACCEPTED_AT),
        new TermsSnapshot.Consent(ACCEPTED_AT),
        GENERATED_AT);
  }

  public static TermsSnapshot.Item item(String dependentName, String schoolName) {
    return new TermsSnapshot.Item(
        dependentName,
        LocalDate.of(2018, 5, 10),
        schoolName,
        address("Quadra QNL 5, Conjunto A", "7", "Brasília", "DF"),
        List.of(
            new TermsSnapshot.Slot(
                DayOfWeek.MONDAY, RouteLeg.OUTBOUND, OperationShift.MORNING, LocalTime.of(6, 40)),
            new TermsSnapshot.Slot(
                DayOfWeek.MONDAY,
                RouteLeg.RETURN,
                OperationShift.AFTERNOON,
                LocalTime.of(12, 10))));
  }

  public static TermsSnapshot.Terms terms(
      BigDecimal enrollmentFee, AdjustmentPolicy adjustment, CancellationPolicy cancellation) {
    return new TermsSnapshot.Terms(
        LocalDate.of(2027, 2, 1),
        LocalDate.of(2027, 12, 15),
        new BigDecimal("4200.00"),
        12,
        new BigDecimal("350.00"),
        new BigDecimal("350.00"),
        5,
        enrollmentFee,
        adjustment,
        cancellation);
  }

  public static List<TermsSnapshot.Credential> driverCredentials() {
    return List.of(
        new TermsSnapshot.Credential(
            CredentialRequirement.DRIVER_LICENSE, "01234567890", LocalDate.of(2030, 3, 1)),
        new TermsSnapshot.Credential(
            CredentialRequirement.SCHOOL_DRIVER_COURSE, "CURSO-778", LocalDate.of(2028, 6, 30)),
        new TermsSnapshot.Credential(CredentialRequirement.CRIMINAL_RECORD, "CERT-99", null),
        new TermsSnapshot.Credential(
            CredentialRequirement.VEHICLE_REGISTRATION, "RENAVAM-1", LocalDate.of(2027, 9, 30)),
        new TermsSnapshot.Credential(
            CredentialRequirement.VEHICLE_INSPECTION, "VIST-2026-11", LocalDate.of(2027, 5, 31)),
        new TermsSnapshot.Credential(
            CredentialRequirement.SCHOOL_VEHICLE_AUTHORIZATION,
            "AUT-ESC-55",
            LocalDate.of(2027, 12, 31)));
  }

  public static List<TermsSnapshot.Credential> withMunicipalAuthorization() {
    List<TermsSnapshot.Credential> credentials = new ArrayList<>(driverCredentials());
    credentials.add(
        new TermsSnapshot.Credential(
            CredentialRequirement.MUNICIPAL_AUTHORIZATION, "12345", LocalDate.of(2026, 12, 31)));
    return credentials;
  }

  public static TermsSnapshot.Address address(
      String street, String number, String cityName, String stateUf) {
    return new TermsSnapshot.Address(
        "72000000", street, number, null, "Taguatinga Norte", cityName, stateUf);
  }
}
