package br.com.vanep.clientlookup.repository;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.shared.text.AccentInsensitiveMatch;
import br.com.vanep.shared.text.LikePatterns;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

final class ClientSearchCriteria {

  private static final String ID = "id";
  private static final String NAME = "name";
  private static final Set<ContractStatus> EVERY_STATUS = EnumSet.allOf(ContractStatus.class);
  private static final List<String> PHONE_PUNCTUATION = List.of(" ", "(", ")", "-", "+", ".");

  private final CriteriaBuilder cb;
  private final CriteriaQuery<?> query;
  private final Root<ClientModel> client;
  private final From<?, ?> user;

  ClientSearchCriteria(
      CriteriaBuilder cb, CriteriaQuery<?> query, Root<ClientModel> client, From<?, ?> user) {
    this.cb = cb;
    this.query = query;
    this.client = client;
    this.user = user;
  }

  Predicate[] matching(ClientSearchFilter filter) {
    List<Predicate> predicates = new ArrayList<>();
    String foldedText = filter.foldedText();
    if (foldedText != null) {
      predicates.add(matchingText(foldedText, filter));
    }
    if (!filter.contractStates().isEmpty()) {
      predicates.add(
          cb.or(
              filter.contractStates().stream()
                  .map(state -> matching(state))
                  .toArray(Predicate[]::new)));
    }
    if (filter.createdFrom() != null) {
      predicates.add(cb.greaterThanOrEqualTo(client.get("createdAt"), filter.createdFrom()));
    }
    return predicates.toArray(Predicate[]::new);
  }

  List<Order> newestFirst() {
    return List.of(cb.desc(client.get("createdAt")), cb.desc(client.get(ID)));
  }

  Predicate matchingText(String foldedText, ClientSearchFilter filter) {
    List<Predicate> alternatives = new ArrayList<>();
    alternatives.add(contains(user.get(NAME), foldedText));
    alternatives.add(contains(user.get("email"), foldedText));
    alternatives.add(havingDependentNamed(foldedText));
    alternatives.add(havingDriverNamed(foldedText));
    alternatives.add(livingIn(foldedText));
    if (filter.cpf() != null) {
      alternatives.add(cb.equal(user.get("document"), filter.cpf()));
    }
    if (filter.phoneDigits() != null) {
      alternatives.add(
          cb.like(phoneDigits(user.get("phone")), LikePatterns.contains(filter.phoneDigits())));
    }
    return cb.or(alternatives.toArray(Predicate[]::new));
  }

  Predicate matching(ClientContractState state) {
    return switch (state) {
      case CONTRACTED -> havingContract(ContractStatus.SIGNED_AND_NOT_ENDED);
      case SIGNING ->
          cb.and(
              havingContract(Set.of(ContractStatus.AWAITING_SIGNATURES)),
              cb.not(havingContract(ContractStatus.SIGNED_AND_NOT_ENDED)));
      case ENDED ->
          cb.and(
              havingContract(ContractStatus.CLOSED),
              cb.not(havingContract(ContractStatus.IN_PROGRESS)));
      case NONE -> cb.not(havingContract(EVERY_STATUS));
    };
  }

  private Predicate havingContract(Set<ContractStatus> statuses) {
    Subquery<Long> contracts = query.subquery(Long.class);
    Root<ContractModel> contract = contracts.from(ContractModel.class);
    Join<?, ?> link = contract.join("clientDriver");
    contracts
        .select(contract.get(ID))
        .where(cb.equal(link.get("client"), client), contract.get("status").in(statuses));
    return cb.exists(contracts);
  }

  private Predicate havingDependentNamed(String foldedText) {
    Subquery<Long> dependents = query.subquery(Long.class);
    Root<DependentModel> dependent = dependents.from(DependentModel.class);
    dependents
        .select(dependent.get(ID))
        .where(
            cb.equal(dependent.get("clientId"), client.get(ID)),
            contains(dependent.get(NAME), foldedText));
    return cb.exists(dependents);
  }

  private Predicate havingDriverNamed(String foldedText) {
    Subquery<Long> links = query.subquery(Long.class);
    Root<ClientDriverModel> link = links.from(ClientDriverModel.class);
    Join<?, ?> driverUser = link.join("driver").join("user");
    links
        .select(link.get(ID))
        .where(cb.equal(link.get("client"), client), contains(driverUser.get(NAME), foldedText));
    return cb.exists(links);
  }

  private Predicate livingIn(String foldedText) {
    Subquery<Long> addresses = query.subquery(Long.class);
    Root<AddressModel> address = addresses.from(AddressModel.class);
    Join<?, ?> city = address.join("city", JoinType.INNER);
    addresses
        .select(address.get(ID))
        .where(
            cb.equal(address.get(ID), user.get("addressId")),
            cb.or(
                contains(city.get(NAME), foldedText),
                contains(address.get("neighborhood"), foldedText)));
    return cb.exists(addresses);
  }

  private Predicate contains(Expression<String> column, String foldedText) {
    return AccentInsensitiveMatch.contains(cb, column, foldedText);
  }

  private Expression<String> phoneDigits(Expression<String> phone) {
    Expression<String> digits = phone;
    for (String mark : PHONE_PUNCTUATION) {
      digits = cb.function("replace", String.class, digits, cb.literal(mark), cb.literal(""));
    }
    return digits;
  }
}
