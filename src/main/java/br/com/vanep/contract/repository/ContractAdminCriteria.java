package br.com.vanep.contract.repository;

import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.shared.text.AccentNormalizer;
import br.com.vanep.shared.text.LikePatterns;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Sort;

// The one place where the admin listing turns a contract and its document into SQL: the situation
// rules below mirror ContractSituation.deriveFrom, and ContractAdminQueryRepositoryTest proves both
// agree for every reachable state.
final class ContractAdminCriteria {

  private static final String ID = "id";
  private static final String UPDATED_AT = "updatedAt";

  private final CriteriaBuilder cb;
  private final Root<ContractModel> contract;
  private final Join<ContractModel, ContractDocumentModel> document;
  private final Path<String> clientName;
  private final Path<String> driverName;
  private final Path<String> driverToken;

  private ContractAdminCriteria(
      CriteriaBuilder cb,
      Root<ContractModel> contract,
      Join<ContractModel, ContractDocumentModel> document,
      Path<String> clientName,
      Path<String> driverName,
      Path<String> driverToken) {
    this.cb = cb;
    this.contract = contract;
    this.document = document;
    this.clientName = clientName;
    this.driverName = driverName;
    this.driverToken = driverToken;
  }

  // The page also loads the link and both parties, so it needs no further statement per row.
  static ContractAdminCriteria forPage(CriteriaBuilder cb, Root<ContractModel> contract) {
    return create(cb, contract, true);
  }

  // The count joins the parties exactly like the page does, so both agree on the total.
  static ContractAdminCriteria forCount(CriteriaBuilder cb, Root<ContractModel> contract) {
    return create(cb, contract, false);
  }

  static ContractAdminCriteria create(
      CriteriaBuilder cb, Root<ContractModel> contract, boolean fetching) {
    Join<?, ?> link = join(contract, "clientDriver", fetching);
    Join<?, ?> client = join(link, "client", fetching);
    Join<?, ?> clientUser = join(client, "user", fetching);
    Join<?, ?> driver = join(link, "driver", fetching);
    Join<?, ?> driverUser = join(driver, "user", fetching);
    if (fetching) {
      link.fetch("blockedBy", JoinType.LEFT);
    }
    Join<ContractModel, ContractDocumentModel> document =
        contract.join(ContractDocumentModel.class, JoinType.LEFT);
    document.on(cb.equal(document.get("contractId"), contract.get(ID)));
    return new ContractAdminCriteria(
        cb,
        contract,
        document,
        clientUser.get("name"),
        driverUser.get("name"),
        driver.get("token"));
  }

  // A Hibernate fetch join is also a join, so the filters reuse it instead of joining twice.
  private static Join<?, ?> join(From<?, ?> from, String attribute, boolean fetching) {
    return fetching ? (Join<?, ?>) from.fetch(attribute) : from.join(attribute);
  }

  List<Predicate> matching(ContractAdminFilter filter) {
    List<Predicate> predicates = new ArrayList<>();
    if (filter.hasStatusGroup()) {
      predicates.add(matchingAnyStatusOf(filter));
    }
    if (filter.text() != null) {
      predicates.add(matchingText(filter.text()));
    }
    if (filter.driverToken() != null) {
      predicates.add(cb.equal(driverToken, filter.driverToken()));
    }
    if (filter.updatedFrom() != null) {
      predicates.add(cb.greaterThanOrEqualTo(lastActivity(), filter.updatedFrom()));
    }
    if (filter.documentStatus() != null) {
      predicates.add(cb.equal(document.get("status"), filter.documentStatus()));
    }
    return predicates;
  }

  List<Order> orderedByLastActivity(Sort.Direction direction) {
    Expression<Instant> lastActivity = lastActivity();
    return List.of(
        direction.isAscending() ? cb.asc(lastActivity) : cb.desc(lastActivity),
        cb.desc(contract.get(ID)));
  }

  // A contract without document has a null document.updatedAt, which never wins the comparison.
  Expression<Instant> lastActivity() {
    Path<Instant> documentUpdatedAt = document.get(UPDATED_AT);
    Path<Instant> contractUpdatedAt = contract.get(UPDATED_AT);
    return cb.<Instant>selectCase()
        .when(cb.greaterThan(documentUpdatedAt, contractUpdatedAt), documentUpdatedAt)
        .otherwise(contractUpdatedAt);
  }

  Predicate matchingAnyStatusOf(ContractAdminFilter filter) {
    List<Predicate> alternatives = new ArrayList<>();
    filter.situations().forEach(situation -> alternatives.add(matching(situation)));
    if (filter.needsAction()) {
      alternatives.add(needingAction());
    }
    return cb.or(alternatives.toArray(Predicate[]::new));
  }

  Predicate matching(ContractSituation situation) {
    return switch (situation) {
      case SIGNED -> hasStatus(ContractStatus.SIGNED);
      case ACTIVE -> hasStatus(ContractStatus.ACTIVE);
      case SUSPENDED -> hasStatus(ContractStatus.SUSPENDED);
      case ENDED -> hasStatus(ContractStatus.ENDED);
      case TERMINATED -> hasStatus(ContractStatus.TERMINATED);
      case CANCELLED -> hasStatus(ContractStatus.CANCELLED);
      case SUPERSEDED -> hasStatus(ContractStatus.SUPERSEDED);
      case AWAITING_SIGNATURES -> cb.and(awaitingSignatures(), cb.isNull(document.get(ID)));
      case GENERATING_DOCUMENT -> awaitingWithDocument(ContractDocumentStatus.PENDING);
      case DOCUMENT_FAILED -> awaitingWithDocument(ContractDocumentStatus.FAILED);
      case AWAITING_SEND -> cb.and(awaitingReadyDocument(), notSent(), cb.isNull(sendFailedAt()));
      case SEND_FAILED -> cb.and(awaitingReadyDocument(), notSent(), cb.isNotNull(sendFailedAt()));
      case AWAITING_CLIENT ->
          cb.and(
              awaitingReadyDocument(),
              sent(),
              cb.isNull(driverSignedAt()),
              cb.isNull(clientSignedAt()));
      case AWAITING_DRIVER ->
          cb.and(
              awaitingReadyDocument(),
              sent(),
              cb.isNull(driverSignedAt()),
              cb.isNotNull(clientSignedAt()));
      case FINISHING -> cb.and(awaitingReadyDocument(), sent(), cb.isNotNull(driverSignedAt()));
    };
  }

  Predicate needingAction() {
    Predicate deliveryProblem =
        cb.or(
            cb.isNotNull(document.get("signatureDeliveryFailedAt")),
            cb.isNotNull(document.get("signatureDocumentMissingAt")));
    return cb.or(
        matching(ContractSituation.DOCUMENT_FAILED),
        matching(ContractSituation.SEND_FAILED),
        cb.and(
            cb.or(
                matching(ContractSituation.AWAITING_CLIENT),
                matching(ContractSituation.AWAITING_DRIVER)),
            deliveryProblem));
  }

  Predicate matchingText(String text) {
    String foldedText = AccentNormalizer.normalize(text);
    String tokenPrefix = text.toLowerCase(Locale.ROOT);
    return cb.or(
        containsFolded(clientName, foldedText),
        containsFolded(driverName, foldedText),
        cb.like(
            cb.lower(contract.get("token")),
            LikePatterns.startsWith(tokenPrefix),
            LikePatterns.ESCAPE));
  }

  private Predicate containsFolded(Path<String> name, String foldedText) {
    Expression<String> folded =
        cb.lower(
            cb.function(
                "translate",
                String.class,
                name,
                cb.literal(AccentNormalizer.ACCENTED_CHARACTERS),
                cb.literal(AccentNormalizer.UNACCENTED_CHARACTERS)));
    return cb.like(folded, LikePatterns.contains(foldedText), LikePatterns.ESCAPE);
  }

  private Predicate hasStatus(ContractStatus status) {
    return cb.equal(contract.get("status"), status);
  }

  private Predicate awaitingSignatures() {
    return hasStatus(ContractStatus.AWAITING_SIGNATURES);
  }

  private Predicate awaitingWithDocument(ContractDocumentStatus status) {
    return cb.and(awaitingSignatures(), cb.equal(document.get("status"), status));
  }

  private Predicate awaitingReadyDocument() {
    return awaitingWithDocument(ContractDocumentStatus.READY);
  }

  private Predicate sent() {
    return cb.isNotNull(document.get("signatureSentAt"));
  }

  private Predicate notSent() {
    return cb.isNull(document.get("signatureSentAt"));
  }

  private Path<Instant> sendFailedAt() {
    return document.get("signatureSendFailedAt");
  }

  private Path<Instant> clientSignedAt() {
    return document.get("signatureClientSignedAt");
  }

  private Path<Instant> driverSignedAt() {
    return document.get("signatureDriverSignedAt");
  }
}
