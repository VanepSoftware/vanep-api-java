package br.com.vanep.contractdocument.repository;

import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.signature.enums.SignatureProvider;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContractDocumentRepository extends JpaRepository<ContractDocumentModel, Long> {
  String LAST_SIGNATURE_NEWS =
      """
      greatest(
        document.signatureSentAt,
        coalesce(document.signatureClientSignedAt, document.signatureSentAt),
        coalesce(document.signatureDriverSignedAt, document.signatureSentAt),
        coalesce(document.signatureLastReconciledAt, document.signatureSentAt))
      """;

  @Query(
      """
      select document from ContractDocumentModel document
      join fetch document.template
      where document.contractId = :contractId
      """)
  Optional<ContractDocumentModel> findByContractId(Long contractId);

  @Query(
      """
      select document from ContractDocumentModel document
      join fetch document.template
      where document.contractId in :contractIds
      """)
  List<ContractDocumentModel> findByContractIdIn(Collection<Long> contractIds);

  // Native query so a soft-deleted contract's document is still locked and printed, and only
  // contract_document is locked by FOR UPDATE.
  @Query(
      value =
          """
          SELECT * FROM contract_document
          WHERE contract_id IN (SELECT id FROM contract WHERE token = :contractToken)
          FOR UPDATE
          """,
      nativeQuery = true)
  Optional<ContractDocumentModel> lockByContractToken(@Param("contractToken") String contractToken);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.status = br.com.vanep.contractdocument.enums.ContractDocumentStatus.READY,
        document.pdfMediaId = :pdfMediaId,
        document.pdfSha256 = :pdfSha256,
        document.renderedAt = :renderedAt,
        document.failureCode = null,
        document.failedAt = null,
        document.updatedAt = case
          when :renderedAt > document.updatedAt then :renderedAt
          else document.updatedAt
        end
      where document.id = :id
        and document.status <> br.com.vanep.contractdocument.enums.ContractDocumentStatus.READY
      """)
  int markReady(Long id, Long pdfMediaId, String pdfSha256, Instant renderedAt);

  // PENDING -> FAILED is written by ContractDocumentFailureListener inside a savepoint, not here.
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.status = br.com.vanep.contractdocument.enums.ContractDocumentStatus.PENDING,
        document.renderJobToken = :renderJobToken,
        document.failureCode = null,
        document.failedAt = null,
        document.updatedAt = case
          when :updatedAt > document.updatedAt then :updatedAt
          else document.updatedAt
        end
      where document.id = :id
        and document.status = br.com.vanep.contractdocument.enums.ContractDocumentStatus.FAILED
      """)
  int markPending(Long id, String renderJobToken, Instant updatedAt);

  Optional<ContractDocumentModel> findBySignatureProviderDocumentId(String providerDocumentId);

  @Query(
      value =
          """
          SELECT * FROM contract_document
          WHERE signature_provider_document_id = :providerDocumentId
          FOR UPDATE
          """,
      nativeQuery = true)
  Optional<ContractDocumentModel> lockBySignatureProviderDocumentId(String providerDocumentId);

  // Overdue turns and contracts without recent news share one limit, oldest news first, because
  // each one costs a call to the provider.
  @Query(
      """
      select document from ContractDocumentModel document
      join ContractModel contract on contract.id = document.contractId
      where document.signatureSentAt is not null
        and document.signatureFinishedAt is null
        and document.cancelReason is null
        and contract.status = br.com.vanep.contract.enums.ContractStatus.AWAITING_SIGNATURES
        and (document.signatureDocumentMissingAt is null
          or document.signatureDocumentMissingAt < :staleCutoff)
        and (
          (document.signatureClientSignedAt is null
            and document.signatureSentAt < :deadlineCutoff
            and (document.signatureLastReconciledAt is null
              or document.signatureLastReconciledAt < timestampadd(SECOND, :deadlineSeconds, document.signatureSentAt)))
          or (document.signatureDriverSignedAt is null
            and document.signatureClientSignedAt < :deadlineCutoff
            and (document.signatureLastReconciledAt is null
              or document.signatureLastReconciledAt < timestampadd(SECOND, :deadlineSeconds, document.signatureClientSignedAt)))
      """
          + " or "
          + LAST_SIGNATURE_NEWS
          + " < :staleCutoff) order by "
          + LAST_SIGNATURE_NEWS
          + ", document.id")
  List<ContractDocumentModel> findDueForSignatureSweep(
      Instant deadlineCutoff, long deadlineSeconds, Instant staleCutoff, Limit limit);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.signatureSendJobToken = :sendJobToken,
        document.signatureSendFailureCode = null,
        document.signatureSendFailedAt = null,
        document.updatedAt = case
          when :updatedAt > document.updatedAt then :updatedAt
          else document.updatedAt
        end
      where document.id = :id
        and document.signatureProviderDocumentId is null
        and document.cancelReason is null
      """)
  int markSendRequested(Long id, String sendJobToken, Instant updatedAt);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.signatureProvider = :provider,
        document.signatureProviderDocumentId = :providerDocumentId,
        document.signatureSandbox = :sandbox,
        document.signatureClientSignatureId = :clientSignatureId,
        document.signatureDriverSignatureId = :driverSignatureId,
        document.signatureClientUrl = :clientUrl,
        document.signatureDriverUrl = :driverUrl,
        document.signatureSentAt = :sentAt,
        document.signatureSendFailureCode = null,
        document.signatureSendFailedAt = null,
        document.updatedAt = case
          when :sentAt > document.updatedAt then :sentAt
          else document.updatedAt
        end
      where document.id = :id
        and document.signatureProviderDocumentId is null
        and document.cancelReason is null
      """)
  int markSent(
      Long id,
      SignatureProvider provider,
      String providerDocumentId,
      boolean sandbox,
      String clientSignatureId,
      String driverSignatureId,
      String clientUrl,
      String driverUrl,
      Instant sentAt);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.signatureClientSignedAt = :signedAt,
        document.updatedAt = case
          when :signedAt > document.updatedAt then :signedAt
          else document.updatedAt
        end
      where document.id = :id
        and document.signatureSentAt is not null
        and document.signatureClientSignedAt is null
        and document.cancelReason is null
      """)
  int markClientSigned(Long id, Instant signedAt);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.signatureDriverSignedAt = :signedAt,
        document.updatedAt = case
          when :signedAt > document.updatedAt then :signedAt
          else document.updatedAt
        end
      where document.id = :id
        and document.signatureClientSignedAt is not null
        and document.signatureDriverSignedAt is null
        and document.cancelReason is null
      """)
  int markDriverSigned(Long id, Instant signedAt);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.signedPdfMediaId = :signedPdfMediaId,
        document.signedPdfSha256 = :signedPdfSha256,
        document.padesMediaId = :padesMediaId,
        document.signatureFinishedAt = :finishedAt,
        document.updatedAt = case
          when :finishedAt > document.updatedAt then :finishedAt
          else document.updatedAt
        end
      where document.id = :id
        and document.signatureDriverSignedAt is not null
        and document.signatureFinishedAt is null
        and document.cancelReason is null
      """)
  int markFinished(
      Long id,
      Long signedPdfMediaId,
      String signedPdfSha256,
      Long padesMediaId,
      Instant finishedAt);

  // A finished document can still be cancelled: another contract may have taken the slot.
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.cancelReason = :cancelReason,
        document.refusalReason = :refusalReason,
        document.refusalNote = :refusalNote,
        document.cancelledAt = :cancelledAt,
        document.updatedAt = case
          when :cancelledAt > document.updatedAt then :cancelledAt
          else document.updatedAt
        end
      where document.id = :id and document.cancelReason is null
      """)
  int markCancelled(
      Long id,
      ContractCancelReason cancelReason,
      @Nullable ContractRefusalReason refusalReason,
      @Nullable String refusalNote,
      Instant cancelledAt);

  // No-op reconciliation sweeps must not advance updatedAt or distort the needs-action queue order.
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.signatureLastReconciledAt = :reconciledAt
      where document.id = :id
        and document.signatureSentAt is not null
        and (document.signatureLastReconciledAt is null
          or document.signatureLastReconciledAt < :reconciledAt)
      """)
  int markReconciled(Long id, Instant reconciledAt);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.signatureDeliveryFailedAt = :failedAt,
        document.updatedAt = case
          when :failedAt > document.updatedAt then :failedAt
          else document.updatedAt
        end
      where document.id = :id
        and document.signatureSentAt is not null
        and document.signatureDeliveryFailedAt is null
      """)
  int markDeliveryFailed(Long id, Instant failedAt);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.updatedAt = case
          when document.signatureDocumentMissingAt is null and :missingAt > document.updatedAt
            then :missingAt
          else document.updatedAt
        end,
        document.signatureDocumentMissingAt = :missingAt
      where document.id = :id
      """)
  int markDocumentMissing(Long id, Instant missingAt);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ContractDocumentModel document
      set document.signatureDocumentMissingAt = null,
        document.updatedAt = case
          when :updatedAt > document.updatedAt then :updatedAt
          else document.updatedAt
        end
      where document.id = :id and document.signatureDocumentMissingAt is not null
      """)
  int markDocumentFound(Long id, Instant updatedAt);
}
