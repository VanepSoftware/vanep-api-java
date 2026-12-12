package br.com.vanep.contractdocument.model;

import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.signature.enums.SignatureProvider;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

// Proof of what was agreed: the contract, template and snapshot are written once on acceptance and
// never changed; printing advances status to READY (final) or FAILED via conditional updates, and
// the signature and cancellation columns also change only through them.
@Entity
@Table(name = "contract_document")
@Getter
@Setter
public class ContractDocumentModel {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "contract_id", nullable = false, updatable = false)
  private Long contractId;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "contract_template_id", nullable = false, updatable = false)
  private ContractTemplateModel template;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "terms_snapshot", nullable = false, updatable = false, columnDefinition = "jsonb")
  private TermsSnapshot termsSnapshot;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private ContractDocumentStatus status;

  @Column(name = "pdf_media_id")
  private Long pdfMediaId;

  @Column(name = "pdf_sha256", length = 64)
  private String pdfSha256;

  @Column(name = "rendered_at")
  private Instant renderedAt;

  @Column(name = "render_job_token", nullable = false, length = 32)
  private String renderJobToken;

  @Enumerated(EnumType.STRING)
  @Column(name = "failure_code", length = 32)
  private ContractDocumentFailureCode failureCode;

  @Column(name = "failed_at")
  private Instant failedAt;

  @Column(name = "signature_send_job_token", length = 32)
  private String signatureSendJobToken;

  @Enumerated(EnumType.STRING)
  @Column(name = "signature_send_failure_code", length = 32)
  private SignatureSendFailureCode signatureSendFailureCode;

  @Column(name = "signature_send_failed_at")
  private Instant signatureSendFailedAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "signature_provider", length = 16)
  private SignatureProvider signatureProvider;

  @Column(name = "signature_provider_document_id", length = 64)
  private String signatureProviderDocumentId;

  @Column(name = "signature_sandbox")
  private Boolean signatureSandbox;

  @Column(name = "signature_client_signature_id", length = 64)
  private String signatureClientSignatureId;

  @Column(name = "signature_driver_signature_id", length = 64)
  private String signatureDriverSignatureId;

  @Column(name = "signature_client_url", length = 512)
  private String signatureClientUrl;

  @Column(name = "signature_driver_url", length = 512)
  private String signatureDriverUrl;

  @Column(name = "signature_sent_at")
  private Instant signatureSentAt;

  @Column(name = "signature_client_signed_at")
  private Instant signatureClientSignedAt;

  @Column(name = "signature_driver_signed_at")
  private Instant signatureDriverSignedAt;

  @Column(name = "signature_finished_at")
  private Instant signatureFinishedAt;

  @Column(name = "signed_pdf_media_id")
  private Long signedPdfMediaId;

  @Column(name = "signed_pdf_sha256", length = 64)
  private String signedPdfSha256;

  @Column(name = "pades_media_id")
  private Long padesMediaId;

  @Column(name = "signature_delivery_failed_at")
  private Instant signatureDeliveryFailedAt;

  @Column(name = "signature_last_reconciled_at")
  private Instant signatureLastReconciledAt;

  @Column(name = "signature_document_missing_at")
  private Instant signatureDocumentMissingAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "cancel_reason", length = 24)
  private ContractCancelReason cancelReason;

  @Enumerated(EnumType.STRING)
  @Column(name = "refusal_reason", length = 32)
  private ContractRefusalReason refusalReason;

  @Column(name = "refusal_note", length = 280)
  private String refusalNote;

  @Column(name = "cancelled_at")
  private Instant cancelledAt;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  // Set on insert only: every later change goes through the repository's guarded updates.
  @CreationTimestamp
  @Column(name = "updated_at", nullable = false, updatable = false)
  private Instant updatedAt;

  public boolean isSent() {
    return signatureSentAt != null;
  }

  // True as soon as the sending was asked for: the provider may have a document Vanep does not
  // know.
  public boolean isSendingRequested() {
    return signatureSendJobToken != null || signatureProviderDocumentId != null;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record TermsSnapshot(
      int version,
      String contractToken,
      Client client,
      Driver driver,
      Vehicle vehicle,
      List<Credential> credentials,
      List<Item> items,
      Terms terms,
      Proposal proposal,
      Consent consent,
      Instant generatedAt) {
    public static final int CURRENT_VERSION = 1;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Address(
        @Nullable String zipCode,
        String street,
        @Nullable String number,
        @Nullable String complement,
        @Nullable String neighborhood,
        String cityName,
        String stateUf) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Client(
        String name, String cpf, String email, @Nullable String phone, Address address) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Driver(
        String name, String cpf, String cnpj, Address address, @Nullable String cnhCategory) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Vehicle(
        @Nullable String plate,
        @Nullable String brand,
        @Nullable String model,
        @Nullable Integer manufactureYear,
        @Nullable String color,
        Integer capacity) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Credential(
        CredentialRequirement requirement,
        @Nullable String number,
        @Nullable LocalDate validUntil) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Slot(
        DayOfWeek weekday, RouteLeg leg, OperationShift shift, LocalTime pickupTime) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Item(
        String dependentName,
        LocalDate dependentBirthDate,
        String schoolName,
        Address pickup,
        List<Slot> slots) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Terms(
        LocalDate startsOn,
        LocalDate endsOn,
        BigDecimal totalAmount,
        int installments,
        BigDecimal installmentAmount,
        BigDecimal lastInstallmentAmount,
        int dueDay,
        BigDecimal enrollmentFee,
        AdjustmentPolicy adjustmentPolicy,
        CancellationPolicy cancellationPolicy) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Proposal(String token, int version, Instant acceptedAt) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Consent(Instant childDataConsentAt) {}
  }
}
