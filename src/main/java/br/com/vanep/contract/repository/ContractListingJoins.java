package br.com.vanep.contract.repository;

import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.shared.text.AccentNormalizer;
import br.com.vanep.shared.text.LikePatterns;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

// What the admin listing and "my contracts" share: the joins to the link and both parties, the
// optional document, the last activity of the contract and the accent-insensitive name search.
final class ContractListingJoins {

  private static final String ID = "id";
  private static final String UPDATED_AT = "updatedAt";

  private final CriteriaBuilder cb;
  private final Root<ContractModel> contract;
  private final Path<String> clientName;
  private final Path<String> driverName;
  private final Path<String> driverDisplayName;
  private final Path<Long> clientUserId;
  private final Path<Long> driverUserId;
  private final Path<String> driverToken;
  private @Nullable Join<ContractModel, ContractDocumentModel> document;

  private ContractListingJoins(CriteriaBuilder cb, Root<ContractModel> contract, boolean fetching) {
    this.cb = cb;
    this.contract = contract;
    Join<?, ?> link = join(contract, "clientDriver", fetching);
    Join<?, ?> client = join(link, "client", fetching);
    Join<?, ?> clientUser = join(client, "user", fetching);
    Join<?, ?> driver = join(link, "driver", fetching);
    Join<?, ?> driverUser = join(driver, "user", fetching);
    if (fetching) {
      link.fetch("blockedBy", JoinType.LEFT);
    }
    this.clientName = clientUser.get("name");
    this.driverName = driverUser.get("name");
    this.driverDisplayName = driver.get("displayName");
    this.clientUserId = clientUser.get(ID);
    this.driverUserId = driverUser.get(ID);
    this.driverToken = driver.get("token");
  }

  // The page also loads the link and both parties, so it needs no further statement per row.
  static ContractListingJoins forPage(CriteriaBuilder cb, Root<ContractModel> contract) {
    return new ContractListingJoins(cb, contract, true);
  }

  // The count joins the parties exactly like the page does, so both agree on the total.
  static ContractListingJoins forCount(CriteriaBuilder cb, Root<ContractModel> contract) {
    return new ContractListingJoins(cb, contract, false);
  }

  // A Hibernate fetch join is also a join, so the filters reuse it instead of joining twice.
  private static Join<?, ?> join(From<?, ?> from, String attribute, boolean fetching) {
    return fetching ? (Join<?, ?>) from.fetch(attribute) : from.join(attribute);
  }

  // The contract has no JPA association to its document: the foreign key lives on the document.
  Join<ContractModel, ContractDocumentModel> document() {
    Join<ContractModel, ContractDocumentModel> joined = document;
    if (joined == null) {
      joined = contract.join(ContractDocumentModel.class, JoinType.LEFT);
      joined.on(cb.equal(joined.get("contractId"), contract.get(ID)));
      document = joined;
    }
    return joined;
  }

  Root<ContractModel> contract() {
    return contract;
  }

  Path<String> clientName() {
    return clientName;
  }

  Path<String> driverName() {
    return driverName;
  }

  Path<String> driverDisplayName() {
    return driverDisplayName;
  }

  Path<Long> clientUserId() {
    return clientUserId;
  }

  Path<Long> driverUserId() {
    return driverUserId;
  }

  Path<String> driverToken() {
    return driverToken;
  }

  // A contract without document has a null document.updatedAt, which never wins the comparison.
  Expression<Instant> lastActivity() {
    Path<Instant> documentUpdatedAt = document().get(UPDATED_AT);
    Path<Instant> contractUpdatedAt = contract.get(UPDATED_AT);
    return cb.<Instant>selectCase()
        .when(cb.greaterThan(documentUpdatedAt, contractUpdatedAt), documentUpdatedAt)
        .otherwise(contractUpdatedAt);
  }

  Expression<String> foldedName(Path<String> name) {
    return cb.lower(
        cb.function(
            "translate",
            String.class,
            name,
            cb.literal(AccentNormalizer.ACCENTED_CHARACTERS),
            cb.literal(AccentNormalizer.UNACCENTED_CHARACTERS)));
  }

  Predicate nameContains(Path<String> name, String foldedText) {
    return cb.like(foldedName(name), LikePatterns.contains(foldedText), LikePatterns.ESCAPE);
  }
}
