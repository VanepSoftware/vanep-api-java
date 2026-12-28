package br.com.vanep.contractdocument.repository;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contracttemplate.enums.ContractTemplateStatus;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import br.com.vanep.contracttemplate.service.PublishedContractTemplates;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.signature.enums.SignatureProvider;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.ToIntFunction;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Limit;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractDocumentRepositoryTest {

  private static final Instant RENDERED_AT = Instant.parse("2027-01-10T15:20:05Z");
  private static final Instant FAILED_AT = Instant.parse("2027-01-10T15:21:00Z");
  private static final Instant SENT_AT = Instant.parse("2027-01-11T12:00:00Z");
  private static final Instant CLIENT_SIGNED_AT = SENT_AT.plusSeconds(3600);
  private static final Instant DRIVER_SIGNED_AT = SENT_AT.plusSeconds(7200);
  private static final Instant FINISHED_AT = SENT_AT.plusSeconds(7260);
  private static final Instant LONG_BEFORE_SENDING = SENT_AT.minusSeconds(86_400);
  private static final long DEADLINE_SECONDS = 48L * 3600L;

  @Autowired private ContractDocumentRepository documents;
  @Autowired private ContractTemplateRepository templates;
  @Autowired private ContractRepository contracts;
  @Autowired private ClientDriverRepository links;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private UserRepository users;
  @Autowired private TransactionTemplate transactions;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private ContractTemplateModel template;

  @BeforeEach
  void setUp() {
    template = templates.save(PublishedContractTemplates.contractV1());
  }

  @Test
  void keepsTheWholeTermsSnapshot() {
    TermsSnapshot snapshot = TermsSnapshotFixtures.twoDependentsWithFee();
    ContractDocumentModel saved = documents.save(newPendingDocument(10L, snapshot, "jobtoken01"));

    ContractDocumentModel found = documents.findById(saved.getId()).orElseThrow();

    assertThat(found.getTermsSnapshot()).isEqualTo(snapshot);
    assertThat(found.getStatus()).isEqualTo(ContractDocumentStatus.PENDING);
    assertThat(found.getRenderJobToken()).isEqualTo("jobtoken01");
    assertThat(found.getPdfMediaId()).isNull();
    assertThat(found.getPdfSha256()).isNull();
    assertThat(found.getRenderedAt()).isNull();
    assertThat(found.getCreatedAt()).isNotNull();
  }

  @Test
  void neverRewritesImmutableProofColumns() {
    ContractTemplateModel otherTemplate = new ContractTemplateModel();
    otherTemplate.setContractType(ContractTemplateType.CONTRACT);
    otherTemplate.setVersion(2);
    otherTemplate.setStatus(ContractTemplateStatus.ARCHIVED);
    otherTemplate.setResourcePath("templates/contract/contract-v1.html");
    otherTemplate.setBodySha256(template.getBodySha256());
    otherTemplate.setPublishedAt(Instant.parse("2027-01-11T00:00:00Z"));
    ContractTemplateModel savedOther = templates.save(otherTemplate);

    ContractDocumentModel saved =
        documents.save(newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken01"));

    transactions.executeWithoutResult(
        status -> {
          ContractDocumentModel loaded = documents.findById(saved.getId()).orElseThrow();
          loaded.setContractId(99L);
          loaded.setTemplate(savedOther);
          loaded.setTermsSnapshot(TermsSnapshotFixtures.twoDependentsWithFee());
        });

    transactions.executeWithoutResult(
        status -> {
          ContractDocumentModel found = documents.findById(saved.getId()).orElseThrow();
          assertThat(found.getContractId()).isEqualTo(10L);
          assertThat(found.getTemplate().getId()).isEqualTo(template.getId());
          assertThat(found.getTermsSnapshot()).isEqualTo(TermsSnapshotFixtures.oneDependent());
        });
  }

  @Test
  void findsTheDocumentsOfSeveralContractsWithTheirTemplateInOneStatement() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    documents.save(newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken10"));
    long withOne = countDocumentReads(counter, List.of(10L));

    LongStream.rangeClosed(11, 13)
        .forEach(
            id -> {
              ContractTemplateModel distinct = new ContractTemplateModel();
              distinct.setContractType(ContractTemplateType.CONTRACT);
              distinct.setVersion((int) id);
              distinct.setStatus(ContractTemplateStatus.ARCHIVED);
              distinct.setResourcePath("templates/contract/contract-v1.html");
              distinct.setBodySha256(template.getBodySha256());
              distinct.setPublishedAt(Instant.parse("2027-01-11T00:00:00Z"));
              ContractTemplateModel savedTemplate = templates.save(distinct);
              ContractDocumentModel doc =
                  newPendingDocument(id, TermsSnapshotFixtures.oneDependent(), "jobtoken" + id);
              doc.setTemplate(savedTemplate);
              documents.save(doc);
            });
    long withFour = countDocumentReads(counter, List.of(10L, 11L, 12L, 13L));

    assertThat(withOne).isEqualTo(1);
    assertThat(withFour).isEqualTo(1);
  }

  @Test
  void markReadyMovesPendingAndFailedToReadyAndNeverOverwritesReady() {
    ContractDocumentModel pending =
        documents.save(newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken10"));

    int fromPending =
        transactions.execute(
            status -> documents.markReady(pending.getId(), 1L, "a".repeat(64), RENDERED_AT));
    assertThat(fromPending).isEqualTo(1);

    ContractDocumentModel afterReady = documents.findById(pending.getId()).orElseThrow();
    assertThat(afterReady.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(afterReady.getPdfMediaId()).isEqualTo(1L);
    assertThat(afterReady.getPdfSha256()).isEqualTo("a".repeat(64));
    assertThat(afterReady.getRenderedAt()).isEqualTo(RENDERED_AT);
    assertThat(afterReady.getUpdatedAt()).isEqualTo(RENDERED_AT);
    assertThat(afterReady.getFailureCode()).isNull();
    assertThat(afterReady.getFailedAt()).isNull();

    int secondReady =
        transactions.execute(
            status ->
                documents.markReady(
                    pending.getId(), 2L, "b".repeat(64), RENDERED_AT.plusSeconds(60)));
    assertThat(secondReady).isZero();

    ContractDocumentModel untouched = documents.findById(pending.getId()).orElseThrow();
    assertThat(untouched.getPdfMediaId()).isEqualTo(1L);
    assertThat(untouched.getPdfSha256()).isEqualTo("a".repeat(64));
    assertThat(untouched.getRenderedAt()).isEqualTo(RENDERED_AT);

    ContractDocumentModel failed =
        documents.save(newFailedDocument(11L, ContractDocumentFailureCode.STORAGE_FAILED));

    int fromFailed =
        transactions.execute(
            status -> documents.markReady(failed.getId(), 3L, "c".repeat(64), RENDERED_AT));
    assertThat(fromFailed).isEqualTo(1);

    ContractDocumentModel recovered = documents.findById(failed.getId()).orElseThrow();
    assertThat(recovered.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(recovered.getPdfMediaId()).isEqualTo(3L);
    assertThat(recovered.getPdfSha256()).isEqualTo("c".repeat(64));
    assertThat(recovered.getRenderedAt()).isEqualTo(RENDERED_AT);
    assertThat(recovered.getFailureCode()).isNull();
    assertThat(recovered.getFailedAt()).isNull();
  }

  @Test
  void markPendingOnlyChangesFailedDocumentsAndUpdatesJobToken() {
    ContractDocumentModel doc =
        documents.save(newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken10"));

    Instant retryAt = FAILED_AT.plusSeconds(30);
    int fromPending =
        transactions.execute(status -> documents.markPending(doc.getId(), "newtoken", retryAt));
    assertThat(fromPending).isZero();
    assertThat(documents.findById(doc.getId()).orElseThrow().getRenderJobToken())
        .isEqualTo("jobtoken10");

    ContractDocumentModel failed =
        documents.save(newFailedDocument(11L, ContractDocumentFailureCode.STORAGE_FAILED));

    int fromFailed =
        transactions.execute(
            status -> documents.markPending(failed.getId(), "retrytoken11", retryAt));
    assertThat(fromFailed).isEqualTo(1);

    ContractDocumentModel retried = documents.findById(failed.getId()).orElseThrow();
    assertThat(retried.getStatus()).isEqualTo(ContractDocumentStatus.PENDING);
    assertThat(retried.getRenderJobToken()).isEqualTo("retrytoken11");
    assertThat(retried.getFailureCode()).isNull();
    assertThat(retried.getFailedAt()).isNull();
    assertThat(retried.getUpdatedAt()).isEqualTo(retryAt);

    transactions.executeWithoutResult(
        status -> documents.markReady(failed.getId(), 1L, "a".repeat(64), RENDERED_AT));
    int fromReady =
        transactions.execute(status -> documents.markPending(failed.getId(), "nope", retryAt));
    assertThat(fromReady).isZero();
    ContractDocumentModel stillReady = documents.findById(failed.getId()).orElseThrow();
    assertThat(stillReady.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(stillReady.getRenderJobToken()).isEqualTo("retrytoken11");
  }

  @Test
  void lockByContractTokenLocksExistingAndSoftDeletedContracts() {
    ClientDriverModel link = createLink();
    ContractModel activeContract = createContract(link, "activecontracttoken000001");
    ContractDocumentModel activeDoc =
        documents.save(
            newPendingDocument(
                activeContract.getId(), TermsSnapshotFixtures.oneDependent(), "jobtoken20"));

    Optional<ContractDocumentModel> lockedActive =
        transactions.execute(status -> documents.lockByContractToken(activeContract.getToken()));
    assertThat(lockedActive).isPresent();
    assertThat(lockedActive.get().getId()).isEqualTo(activeDoc.getId());

    ContractModel deletedContract = createContract(link, "deletedcontracttoken00001");
    ContractDocumentModel deletedDoc =
        documents.save(
            newPendingDocument(
                deletedContract.getId(), TermsSnapshotFixtures.oneDependent(), "jobtoken21"));
    contracts.delete(deletedContract);

    Optional<ContractDocumentModel> lockedDeleted =
        transactions.execute(status -> documents.lockByContractToken(deletedContract.getToken()));
    assertThat(lockedDeleted).isPresent();
    assertThat(lockedDeleted.get().getId()).isEqualTo(deletedDoc.getId());

    Optional<ContractDocumentModel> missing =
        transactions.execute(status -> documents.lockByContractToken("unknowncontracttoken00001"));
    assertThat(missing).isEmpty();
  }

  @Test
  void markSentRecordsTheProviderDocumentOnlyOnce() {
    Long id = savePendingDocument(10L);

    assertThat(markSent(id, "provider-document-1", SENT_AT)).isEqualTo(1);
    assertThat(markSent(id, "provider-document-2", SENT_AT.plusSeconds(60))).isZero();

    ContractDocumentModel sent = documents.findById(id).orElseThrow();
    assertThat(sent.getSignatureProvider()).isEqualTo(SignatureProvider.AUTENTIQUE);
    assertThat(sent.getSignatureProviderDocumentId()).isEqualTo("provider-document-1");
    assertThat(sent.getSignatureSandbox()).isTrue();
    assertThat(sent.getSignatureClientSignatureId()).isEqualTo("client-signature");
    assertThat(sent.getSignatureDriverSignatureId()).isEqualTo("driver-signature");
    assertThat(sent.getSignatureClientUrl()).isEqualTo("https://sign.example.com/client");
    assertThat(sent.getSignatureDriverUrl()).isEqualTo("https://sign.example.com/driver");
    assertThat(sent.getSignatureSentAt()).isEqualTo(SENT_AT);
    assertThat(sent.getUpdatedAt()).isEqualTo(SENT_AT);
    assertThat(sent.getSignatureSendFailureCode()).isNull();
    assertThat(sent.getSignatureSendFailedAt()).isNull();
  }

  @Test
  void markSentClearsAPreviousSendFailure() {
    ContractDocumentModel document =
        newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken10");
    document.setSignatureSendFailureCode(SignatureSendFailureCode.PROVIDER_UNAVAILABLE);
    document.setSignatureSendFailedAt(FAILED_AT);
    Long id = documents.save(document).getId();

    assertThat(markSent(id, "provider-document-1", SENT_AT)).isEqualTo(1);

    ContractDocumentModel sent = documents.findById(id).orElseThrow();
    assertThat(sent.getSignatureSentAt()).isEqualTo(SENT_AT);
    assertThat(sent.getUpdatedAt()).isEqualTo(SENT_AT);
    assertThat(sent.getSignatureSendFailureCode()).isNull();
    assertThat(sent.getSignatureSendFailedAt()).isNull();
  }

  @Test
  void markSentRefusesACancelledDocument() {
    Long id = savePendingDocument(10L);
    markCancelled(id, ContractCancelReason.ADMIN_CANCELLED, null, null);

    assertThat(markSent(id, "provider-document-1", SENT_AT)).isZero();
    assertThat(documents.findById(id).orElseThrow().isSent()).isFalse();
  }

  @Test
  void markSendRequestedClearsAPreviousSendFailureAndUpdatesJobToken() {
    ContractDocumentModel document =
        newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken10");
    document.setSignatureSendJobToken("oldjobtoken");
    document.setSignatureSendFailureCode(SignatureSendFailureCode.INVALID_SIGNER_EMAIL);
    document.setSignatureSendFailedAt(FAILED_AT);
    Long id = documents.save(document).getId();

    Instant requestedAt = FAILED_AT.plusSeconds(45);
    assertThat(update(repository -> repository.markSendRequested(id, "newjobtoken", requestedAt)))
        .isEqualTo(1);

    ContractDocumentModel retried = documents.findById(id).orElseThrow();
    assertThat(retried.getSignatureSendJobToken()).isEqualTo("newjobtoken");
    assertThat(retried.getSignatureSendFailureCode()).isNull();
    assertThat(retried.getSignatureSendFailedAt()).isNull();
    assertThat(retried.getUpdatedAt()).isEqualTo(requestedAt);
  }

  @Test
  void markSendRequestedRefusesACancelledDocument() {
    Long id = savePendingDocument(10L);
    markCancelled(id, ContractCancelReason.ADMIN_CANCELLED, null, null);

    assertThat(update(repository -> repository.markSendRequested(id, "newjobtoken", SENT_AT)))
        .isZero();
  }

  @Test
  void markClientSignedNeedsASentDocumentAndKeepsTheFirstSignature() {
    Long id = savePendingDocument(10L);
    assertThat(update(repository -> repository.markClientSigned(id, CLIENT_SIGNED_AT))).isZero();
    markSent(id, "provider-document-1", SENT_AT);

    assertThat(update(repository -> repository.markClientSigned(id, CLIENT_SIGNED_AT)))
        .isEqualTo(1);
    assertThat(update(repository -> repository.markClientSigned(id, DRIVER_SIGNED_AT))).isZero();

    ContractDocumentModel clientSigned = documents.findById(id).orElseThrow();
    assertThat(clientSigned.getSignatureClientSignedAt()).isEqualTo(CLIENT_SIGNED_AT);
    assertThat(clientSigned.getUpdatedAt()).isEqualTo(CLIENT_SIGNED_AT);
  }

  @Test
  void markDriverSignedNeedsTheClientSignatureAndKeepsTheFirstSignature() {
    Long id = savePendingDocument(10L);
    markSent(id, "provider-document-1", SENT_AT);
    assertThat(update(repository -> repository.markDriverSigned(id, DRIVER_SIGNED_AT))).isZero();
    update(repository -> repository.markClientSigned(id, CLIENT_SIGNED_AT));

    assertThat(update(repository -> repository.markDriverSigned(id, DRIVER_SIGNED_AT)))
        .isEqualTo(1);
    assertThat(update(repository -> repository.markDriverSigned(id, FINISHED_AT))).isZero();

    ContractDocumentModel driverSigned = documents.findById(id).orElseThrow();
    assertThat(driverSigned.getSignatureDriverSignedAt()).isEqualTo(DRIVER_SIGNED_AT);
    assertThat(driverSigned.getUpdatedAt()).isEqualTo(DRIVER_SIGNED_AT);
  }

  @Test
  void markFinishedNeedsBothSignaturesAndKeepsTheFirstFiles() {
    Long id = savePendingDocument(10L);
    markSent(id, "provider-document-1", SENT_AT);
    update(repository -> repository.markClientSigned(id, CLIENT_SIGNED_AT));
    assertThat(markFinished(id, 1L, 2L, "a".repeat(64))).isZero();
    update(repository -> repository.markDriverSigned(id, DRIVER_SIGNED_AT));

    assertThat(markFinished(id, 1L, 2L, "a".repeat(64))).isEqualTo(1);
    assertThat(markFinished(id, 3L, 4L, "b".repeat(64))).isZero();

    ContractDocumentModel finished = documents.findById(id).orElseThrow();
    assertThat(finished.getSignedPdfMediaId()).isEqualTo(1L);
    assertThat(finished.getPadesMediaId()).isEqualTo(2L);
    assertThat(finished.getSignedPdfSha256()).isEqualTo("a".repeat(64));
    assertThat(finished.getSignatureFinishedAt()).isEqualTo(FINISHED_AT);
    assertThat(finished.getUpdatedAt()).isEqualTo(FINISHED_AT);
  }

  @Test
  void markCancelledKeepsTheFirstReason() {
    Long id = savePendingDocument(10L);

    assertThat(
            markCancelled(
                id,
                ContractCancelReason.CLIENT_REFUSED,
                ContractRefusalReason.OTHER,
                "Changed plans"))
        .isEqualTo(1);
    assertThat(markCancelled(id, ContractCancelReason.SIGNATURE_EXPIRED, null, null)).isZero();

    ContractDocumentModel cancelled = documents.findById(id).orElseThrow();
    assertThat(cancelled.getCancelReason()).isEqualTo(ContractCancelReason.CLIENT_REFUSED);
    assertThat(cancelled.getRefusalReason()).isEqualTo(ContractRefusalReason.OTHER);
    assertThat(cancelled.getRefusalNote()).isEqualTo("Changed plans");
    assertThat(cancelled.getCancelledAt()).isEqualTo(FINISHED_AT);
    assertThat(cancelled.getUpdatedAt()).isEqualTo(FINISHED_AT);
  }

  @Test
  void aSignatureAfterTheCancellationChangesNothing() {
    Long id = savePendingDocument(10L);
    markSent(id, "provider-document-1", SENT_AT);
    update(repository -> repository.markClientSigned(id, CLIENT_SIGNED_AT));
    markCancelled(id, ContractCancelReason.SIGNATURE_EXPIRED, null, null);

    assertThat(update(repository -> repository.markDriverSigned(id, DRIVER_SIGNED_AT))).isZero();

    assertThat(documents.findById(id).orElseThrow().getSignatureDriverSignedAt()).isNull();
  }

  @Test
  void aFinishedDocumentCanStillBeCancelledWithItsFilesKept() {
    Long id = savePendingDocument(10L);
    markSent(id, "provider-document-1", SENT_AT);
    update(repository -> repository.markClientSigned(id, CLIENT_SIGNED_AT));
    update(repository -> repository.markDriverSigned(id, DRIVER_SIGNED_AT));
    markFinished(id, 1L, 2L, "a".repeat(64));

    assertThat(markCancelled(id, ContractCancelReason.SLOT_TAKEN, null, null)).isEqualTo(1);

    assertThat(documents.findById(id).orElseThrow().getSignedPdfMediaId()).isEqualTo(1L);
  }

  @Test
  void markReconciledOnlyMovesForwardOnASentDocument() {
    Long id = savePendingDocument(10L);
    assertThat(update(repository -> repository.markReconciled(id, CLIENT_SIGNED_AT))).isZero();
    markSent(id, "provider-document-1", SENT_AT);

    assertThat(update(repository -> repository.markReconciled(id, CLIENT_SIGNED_AT))).isEqualTo(1);
    assertThat(update(repository -> repository.markReconciled(id, CLIENT_SIGNED_AT))).isZero();
    assertThat(update(repository -> repository.markReconciled(id, DRIVER_SIGNED_AT))).isEqualTo(1);

    ContractDocumentModel reconciled = documents.findById(id).orElseThrow();
    assertThat(reconciled.getSignatureLastReconciledAt()).isEqualTo(DRIVER_SIGNED_AT);
    assertThat(reconciled.getUpdatedAt()).isEqualTo(SENT_AT);
  }

  @Test
  void markDocumentMissingAndFoundAdvanceUpdatedAtWithoutResettingOnRepeatedMissingChecks() {
    Long id = savePendingDocument(10L);
    markSent(id, "provider-document-1", SENT_AT);

    Instant missingAt = SENT_AT.plusSeconds(120);
    Instant repeatedMissingAt = SENT_AT.plusSeconds(180);
    Instant foundAt = SENT_AT.plusSeconds(240);
    assertThat(update(repository -> repository.markDocumentMissing(id, missingAt))).isEqualTo(1);
    ContractDocumentModel missing = documents.findById(id).orElseThrow();
    assertThat(missing.getSignatureDocumentMissingAt()).isEqualTo(missingAt);
    assertThat(missing.getUpdatedAt()).isEqualTo(missingAt);

    // Repeated missing sweeps advance the backoff timestamp without moving updatedAt.
    assertThat(update(repository -> repository.markDocumentMissing(id, repeatedMissingAt)))
        .isEqualTo(1);
    ContractDocumentModel stillMissing = documents.findById(id).orElseThrow();
    assertThat(stillMissing.getSignatureDocumentMissingAt()).isEqualTo(repeatedMissingAt);
    assertThat(stillMissing.getUpdatedAt()).isEqualTo(missingAt);

    assertThat(update(repository -> repository.markDocumentFound(id, foundAt))).isEqualTo(1);
    assertThat(update(repository -> repository.markDocumentFound(id, foundAt.plusSeconds(60))))
        .isZero();
    ContractDocumentModel found = documents.findById(id).orElseThrow();
    assertThat(found.getSignatureDocumentMissingAt()).isNull();
    assertThat(found.getUpdatedAt()).isEqualTo(foundAt);
  }

  @Test
  void updatedAtNeverMovesBackwardsWhenAnOlderProviderEventArrives() {
    Long id = savePendingDocument(10L);
    markSent(id, "provider-document-1", SENT_AT);
    Instant deliveryFailedAt = SENT_AT.plusSeconds(300);
    Instant earlierClientSignedAt = SENT_AT.plusSeconds(120);

    assertThat(update(repository -> repository.markDeliveryFailed(id, deliveryFailedAt)))
        .isEqualTo(1);
    assertThat(update(repository -> repository.markClientSigned(id, earlierClientSignedAt)))
        .isEqualTo(1);

    ContractDocumentModel updated = documents.findById(id).orElseThrow();
    assertThat(updated.getSignatureClientSignedAt()).isEqualTo(earlierClientSignedAt);
    assertThat(updated.getUpdatedAt()).isEqualTo(deliveryFailedAt);
  }

  @Test
  void markDeliveryFailedKeepsTheFirstFailureOfASentDocument() {
    Long id = savePendingDocument(10L);
    assertThat(update(repository -> repository.markDeliveryFailed(id, FAILED_AT))).isZero();
    markSent(id, "provider-document-1", SENT_AT);

    assertThat(update(repository -> repository.markDeliveryFailed(id, CLIENT_SIGNED_AT)))
        .isEqualTo(1);
    assertThat(update(repository -> repository.markDeliveryFailed(id, DRIVER_SIGNED_AT))).isZero();

    ContractDocumentModel deliveryFailed = documents.findById(id).orElseThrow();
    assertThat(deliveryFailed.getSignatureDeliveryFailedAt()).isEqualTo(CLIENT_SIGNED_AT);
    assertThat(deliveryFailed.getUpdatedAt()).isEqualTo(CLIENT_SIGNED_AT);
  }

  @Test
  void findsADocumentByItsProviderDocumentId() {
    Long id = savePendingDocument(10L);
    markSent(id, "provider-document-1", SENT_AT);

    assertThat(documents.findBySignatureProviderDocumentId("provider-document-1"))
        .hasValueSatisfying(document -> assertThat(document.getId()).isEqualTo(id));
    assertThat(documents.findBySignatureProviderDocumentId("provider-document-2")).isEmpty();
  }

  @Test
  void theSweepReadsOnlySentDocumentsWithoutOutcomeOfContractsAwaitingSignatures() {
    Long due = saveSentDocument(1, SENT_AT);
    savePendingDocument(saveContract(2, ContractStatus.AWAITING_SIGNATURES).getId());
    Long cancelled = saveSentDocument(3, SENT_AT);
    markCancelled(cancelled, ContractCancelReason.SIGNATURE_EXPIRED, null, null);
    Long finished = saveSentDocument(4, SENT_AT);
    update(repository -> repository.markClientSigned(finished, CLIENT_SIGNED_AT));
    update(repository -> repository.markDriverSigned(finished, DRIVER_SIGNED_AT));
    markFinished(finished, 1L, 2L, "a".repeat(64));
    Long ofSignedContract = savePendingDocument(saveContract(5, ContractStatus.SIGNED).getId());
    markSent(ofSignedContract, "provider-document-5", SENT_AT);

    assertThat(findDueIds(LONG_BEFORE_SENDING, FINISHED_AT, 10)).containsExactly(due);
  }

  @Test
  void theSweepReadsTheOldestNewsFirstUpToTheLimit() {
    Long reconciledLast = saveSentDocument(1, SENT_AT);
    update(repository -> repository.markReconciled(reconciledLast, SENT_AT.plusSeconds(900)));
    Long signedSecond = saveSentDocument(2, SENT_AT.plusSeconds(10));
    update(repository -> repository.markClientSigned(signedSecond, SENT_AT.plusSeconds(600)));
    Long sentFirst = saveSentDocument(3, SENT_AT.plusSeconds(300));

    assertThat(findDueIds(LONG_BEFORE_SENDING, FINISHED_AT, 10))
        .containsExactly(sentFirst, signedSecond, reconciledLast);
    assertThat(findDueIds(LONG_BEFORE_SENDING, FINISHED_AT, 2))
        .containsExactly(sentFirst, signedSecond);
  }

  @Test
  void theSweepLeavesOutDocumentsWithRecentNewsWhoseTurnIsNotOverdue() {
    Long clientOverdue = saveSentDocument(1, SENT_AT);
    update(repository -> repository.markReconciled(clientOverdue, FINISHED_AT));
    Long driverInTime = saveSentDocument(2, SENT_AT);
    update(repository -> repository.markClientSigned(driverInTime, FINISHED_AT));
    Long driverOverdue = saveSentDocument(3, SENT_AT.minusSeconds(60));
    update(repository -> repository.markClientSigned(driverOverdue, SENT_AT));
    update(repository -> repository.markReconciled(driverOverdue, FINISHED_AT.plusSeconds(1)));

    Instant now = SENT_AT.plusSeconds(DEADLINE_SECONDS + 1);
    assertThat(findDueIds(now.minusSeconds(DEADLINE_SECONDS), FINISHED_AT, 10))
        .containsExactly(clientOverdue, driverOverdue);
  }

  @Test
  void theSweepSkipsAnOverdueDocumentAlreadyReconciledAfterItsDeadlineUntilStale() {
    Long overdue = saveSentDocument(1, SENT_AT);
    Instant deadline = SENT_AT.plusSeconds(DEADLINE_SECONDS);
    update(repository -> repository.markReconciled(overdue, deadline.plusSeconds(10)));

    Instant rightAfter = deadline.plusSeconds(60);
    assertThat(
            findDueIds(
                rightAfter.minusSeconds(DEADLINE_SECONDS), rightAfter.minusSeconds(3600), 10))
        .isEmpty();

    Instant staleAfter = deadline.plusSeconds(3600 + 60);
    assertThat(
            findDueIds(
                staleAfter.minusSeconds(DEADLINE_SECONDS), staleAfter.minusSeconds(3600), 10))
        .containsExactly(overdue);
  }

  @Test
  void theSweepSkipsADocumentMarkedMissingUntilStale() {
    Long missing = saveSentDocument(1, SENT_AT);
    ContractDocumentModel doc = documents.findById(missing).orElseThrow();
    doc.setSignatureDocumentMissingAt(FINISHED_AT);
    documents.save(doc);

    assertThat(findDueIds(SENT_AT.plusSeconds(1), FINISHED_AT, 10)).isEmpty();
    assertThat(findDueIds(SENT_AT.plusSeconds(1), FINISHED_AT.plusSeconds(1), 10))
        .containsExactly(missing);
  }

  @Test
  void theSweepReadsSeveralDocumentsInOneStatement() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    saveSentDocument(1, SENT_AT);
    long withOne = countSweepReads(counter, 1);

    saveSentDocument(2, SENT_AT);
    saveSentDocument(3, SENT_AT);
    saveSentDocument(4, SENT_AT);
    long withFour = countSweepReads(counter, 4);

    assertThat(withOne).isEqualTo(1);
    assertThat(withFour).isEqualTo(1);
  }

  private int update(ToIntFunction<ContractDocumentRepository> write) {
    return transactions.execute(status -> write.applyAsInt(documents));
  }

  private int markSent(Long id, String providerDocumentId, Instant sentAt) {
    return update(
        repository ->
            repository.markSent(
                id,
                SignatureProvider.AUTENTIQUE,
                providerDocumentId,
                true,
                "client-signature",
                "driver-signature",
                "https://sign.example.com/client",
                "https://sign.example.com/driver",
                sentAt));
  }

  private int markFinished(Long id, Long signedPdfMediaId, Long padesMediaId, String sha256) {
    return update(
        repository ->
            repository.markFinished(id, signedPdfMediaId, sha256, padesMediaId, FINISHED_AT));
  }

  private int markCancelled(
      Long id,
      ContractCancelReason cancelReason,
      ContractRefusalReason refusalReason,
      String refusalNote) {
    return update(
        repository ->
            repository.markCancelled(id, cancelReason, refusalReason, refusalNote, FINISHED_AT));
  }

  private Long savePendingDocument(Long contractId) {
    return documents
        .save(
            newPendingDocument(
                contractId, TermsSnapshotFixtures.oneDependent(), "jobtoken" + contractId))
        .getId();
  }

  private Long saveSentDocument(int index, Instant sentAt) {
    Long id = savePendingDocument(saveContract(index, ContractStatus.AWAITING_SIGNATURES).getId());
    markSent(id, "provider-document-" + index, sentAt);
    return id;
  }

  private ContractModel saveContract(int index, ContractStatus status) {
    ContractModel contract =
        createContract(createLink("family" + index), "sweepcontracttoken" + index);
    contract.setStatus(status);
    return contracts.save(contract);
  }

  private List<Long> findDueIds(Instant deadlineCutoff, Instant staleCutoff, int limit) {
    return documents
        .findDueForSignatureSweep(deadlineCutoff, DEADLINE_SECONDS, staleCutoff, Limit.of(limit))
        .stream()
        .map(document -> document.getId())
        .toList();
  }

  private long countSweepReads(SqlStatementCounter counter, int expected) {
    TransactionTemplate readOnly = new TransactionTemplate(transactions.getTransactionManager());
    readOnly.setReadOnly(true);
    return counter.countStatements(
        () ->
            readOnly.executeWithoutResult(
                status ->
                    assertThat(findDueIds(LONG_BEFORE_SENDING, FINISHED_AT, 10))
                        .hasSize(expected)));
  }

  private ClientDriverModel createLink() {
    return createLink("family");
  }

  private ClientDriverModel createLink(String prefix) {
    UserModel clientUser = new UserModel();
    clientUser.setType(UserType.CLIENT);
    clientUser.setName("Maria Silva");
    clientUser.setEmail(prefix + ".client@example.com");
    clientUser.setDocument(prefix + "-client");
    clientUser.setVerified(true);
    clientUser.setTermsAcceptedAt(Instant.now());
    clientUser = users.save(clientUser);

    ClientModel client = new ClientModel();
    client.setUser(clientUser);
    client = clients.save(client);

    UserModel driverUser = new UserModel();
    driverUser.setType(UserType.DRIVER);
    driverUser.setName("Carlos Ribeiro");
    driverUser.setEmail(prefix + ".driver@example.com");
    driverUser.setDocument(prefix + "-driver");
    driverUser.setVerified(true);
    driverUser.setTermsAcceptedAt(Instant.now());
    driverUser = users.save(driverUser);

    DriverModel driver = new DriverModel();
    driver.setUser(driverUser);
    driver.setDisplayName(driver.getUser().getName());
    driver = drivers.save(driver);

    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    return links.save(link);
  }

  private ContractModel createContract(ClientDriverModel link, String token) {
    ContractModel contract = new ContractModel();
    contract.setToken(token);
    contract.setClientDriver(link);
    contract.setStatus(ContractStatus.AWAITING_SIGNATURES);
    contract.setStartsOn(LocalDate.of(2027, 2, 1));
    contract.setEndsOn(LocalDate.of(2027, 12, 31));
    contract.setTotalAmount(new BigDecimal("1000.00"));
    contract.setInstallments(10);
    contract.setDueDay(10);
    return contracts.save(contract);
  }

  private long countDocumentReads(SqlStatementCounter counter, List<Long> contractIds) {
    TransactionTemplate readOnly = new TransactionTemplate(transactions.getTransactionManager());
    readOnly.setReadOnly(true);
    return counter.countStatements(
        () ->
            readOnly.executeWithoutResult(
                status ->
                    assertThat(documents.findByContractIdIn(contractIds))
                        .hasSize(contractIds.size())
                        .allSatisfy(
                            document ->
                                assertThat(document.getTemplate().getContractType())
                                    .isEqualTo(ContractTemplateType.CONTRACT))));
  }

  // The FAILED state is written by ContractDocumentFailureListener in production.
  private ContractDocumentModel newFailedDocument(
      Long contractId, ContractDocumentFailureCode failureCode) {
    ContractDocumentModel document =
        newPendingDocument(
            contractId, TermsSnapshotFixtures.oneDependent(), "jobtoken" + contractId);
    document.setStatus(ContractDocumentStatus.FAILED);
    document.setFailureCode(failureCode);
    document.setFailedAt(FAILED_AT);
    return document;
  }

  private ContractDocumentModel newPendingDocument(
      Long contractId, TermsSnapshot snapshot, String jobToken) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(contractId);
    document.setTemplate(template);
    document.setTermsSnapshot(snapshot);
    document.setStatus(ContractDocumentStatus.PENDING);
    document.setRenderJobToken(jobToken);
    return document;
  }
}
