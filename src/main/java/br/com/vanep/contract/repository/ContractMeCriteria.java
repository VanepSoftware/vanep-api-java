package br.com.vanep.contract.repository;

import br.com.vanep.contract.enums.ContractMeGroup;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.shared.text.AccentNormalizer;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

// The group orderings are fixed and live in SQL, so a page is cut in the database. The pending
// order mirrors SignatureStatus and SignatureDeadlinePolicy.findTurnDeadline, which the response
// shows as signature.status and signature.deadlineAt; ContractMeQueryRepositoryTest proves it.
final class ContractMeCriteria {

  private static final String ID = "id";

  private final CriteriaBuilder cb;
  private final ContractListingJoins joins;
  private final ContractMeParty party;
  private final Root<ContractModel> contract;

  private ContractMeCriteria(
      CriteriaBuilder cb, ContractListingJoins joins, ContractMeParty party) {
    this.cb = cb;
    this.joins = joins;
    this.party = party;
    this.contract = joins.contract();
  }

  static ContractMeCriteria forPage(
      CriteriaBuilder cb, Root<ContractModel> contract, ContractMeParty party) {
    return new ContractMeCriteria(cb, ContractListingJoins.forPage(cb, contract), party);
  }

  static ContractMeCriteria forCount(
      CriteriaBuilder cb, Root<ContractModel> contract, ContractMeParty party) {
    return new ContractMeCriteria(cb, ContractListingJoins.forCount(cb, contract), party);
  }

  List<Predicate> matching(ContractMeFilter filter, CriteriaQuery<?> query) {
    List<Predicate> predicates = new ArrayList<>();
    predicates.add(belongingToParty());
    predicates.add(contract.get("status").in(filter.group().statuses()));
    if (filter.text() != null) {
      predicates.add(matchingText(filter.text(), query));
    }
    return predicates;
  }

  Predicate belongingToParty() {
    return cb.equal(party.isClient() ? joins.clientUserId() : joins.driverUserId(), party.userId());
  }

  Predicate inAnyGroup() {
    return contract.get("status").in(ContractMeGroup.allStatuses());
  }

  Path<?> status() {
    return contract.get("status");
  }

  List<Order> ordered(ContractMeGroup group) {
    return switch (group) {
      case PENDING -> orderedByTurn();
      case ACTIVE ->
          List.of(
              cb.asc(joins.foldedName(counterpartyName())),
              cb.desc(contract.get("startsOn")),
              cb.desc(contract.get(ID)));
      case CLOSED -> List.of(cb.desc(joins.lastActivity()), cb.desc(contract.get(ID)));
    };
  }

  // The caller's turn first, then the turns that are open, each by the closest deadline. The
  // deadline is the start of the turn plus a constant, so ordering by the start orders by it.
  List<Order> orderedByTurn() {
    return List.of(
        cb.asc(rank(callersTurn())),
        cb.asc(rank(turnIsOpen())),
        cb.asc(turnStartedAt()),
        cb.desc(contract.get(ID)));
  }

  Predicate matchingText(String text, CriteriaQuery<?> query) {
    String foldedText = AccentNormalizer.normalize(text);
    return cb.or(
        joins.nameContains(joins.clientName(), foldedText),
        joins.nameContains(joins.driverDisplayName(), foldedText),
        joins.nameContains(joins.driverName(), foldedText),
        cb.exists(studentsNamed(foldedText, query)));
  }

  // A subquery and not a join, so a contract with two matching students is still one row.
  Subquery<Long> studentsNamed(String foldedText, CriteriaQuery<?> query) {
    Subquery<Long> students = query.subquery(Long.class);
    Root<ContractItemModel> item = students.from(ContractItemModel.class);
    Root<DependentModel> dependent = students.from(DependentModel.class);
    return students
        .select(dependent.get(ID))
        .where(
            cb.equal(item.get("contract"), contract),
            cb.equal(dependent.get(ID), item.get("dependentId")),
            joins.nameContains(dependent.get("name"), foldedText));
  }

  private Path<String> counterpartyName() {
    return party.isClient() ? joins.driverDisplayName() : joins.clientName();
  }

  // SignatureStatus AWAITING_CLIENT or AWAITING_DRIVER: sent and not yet signed by the driver.
  private Predicate turnIsOpen() {
    return cb.and(cb.isNotNull(document().get("signatureSentAt")), cb.isNull(driverSignedAt()));
  }

  private Predicate callersTurn() {
    Predicate clientSigned = cb.isNotNull(document().get("signatureClientSignedAt"));
    return cb.and(turnIsOpen(), party.isClient() ? cb.not(clientSigned) : clientSigned);
  }

  private Expression<Instant> turnStartedAt() {
    return cb.<Instant>selectCase()
        .when(
            turnIsOpen(),
            cb.coalesce(
                document().<Instant>get("signatureClientSignedAt"),
                document().<Instant>get("signatureSentAt")))
        .otherwise(cb.nullLiteral(Instant.class));
  }

  private Expression<Integer> rank(Predicate first) {
    return cb.<Integer>selectCase().when(first, 0).otherwise(1);
  }

  private Path<Instant> driverSignedAt() {
    return document().get("signatureDriverSignedAt");
  }

  private Join<ContractModel, ContractDocumentModel> document() {
    return joins.document();
  }
}
