package br.com.vanep.contractdocument.repository;

import br.com.vanep.contractdocument.model.ContractDocumentModel;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContractDocumentRepository extends JpaRepository<ContractDocumentModel, Long> {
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
        document.failedAt = null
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
        document.failedAt = null
      where document.id = :id
        and document.status = br.com.vanep.contractdocument.enums.ContractDocumentStatus.FAILED
      """)
  int markPending(Long id, String renderJobToken);
}
