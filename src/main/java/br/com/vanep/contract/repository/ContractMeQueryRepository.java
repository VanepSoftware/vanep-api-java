package br.com.vanep.contract.repository;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

// Each group has a fixed ordering, so the sort of the pageable is never read: only its page.
@Repository
public class ContractMeQueryRepository {

  private final EntityManager entityManager;

  public ContractMeQueryRepository(EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  public Page<ContractModel> findPage(ContractMeFilter filter, Pageable pageable) {
    List<ContractModel> content = findContent(filter, pageable);
    return PageableExecutionUtils.getPage(content, pageable, () -> count(filter));
  }

  public Map<ContractStatus, Long> countByStatus(ContractMeParty party) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<Tuple> query = cb.createTupleQuery();
    Root<ContractModel> contract = query.from(ContractModel.class);
    ContractMeCriteria criteria = ContractMeCriteria.forCount(cb, contract, party);
    query
        .select(cb.tuple(criteria.status().alias("status"), cb.count(contract).alias("total")))
        .where(criteria.belongingToParty(), criteria.inAnyGroup())
        .groupBy(criteria.status());
    Map<ContractStatus, Long> totals = new EnumMap<>(ContractStatus.class);
    entityManager
        .createQuery(query)
        .getResultList()
        .forEach(
            row ->
                totals.put(row.get("status", ContractStatus.class), row.get("total", Long.class)));
    return totals;
  }

  List<ContractModel> findContent(ContractMeFilter filter, Pageable pageable) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<ContractModel> query = cb.createQuery(ContractModel.class);
    Root<ContractModel> contract = query.from(ContractModel.class);
    ContractMeCriteria criteria = ContractMeCriteria.forPage(cb, contract, filter.party());
    query
        .select(contract)
        .where(criteria.matching(filter, query).toArray(Predicate[]::new))
        .orderBy(criteria.ordered(filter.group()));
    TypedQuery<ContractModel> typed = entityManager.createQuery(query);
    if (pageable.isPaged()) {
      typed.setFirstResult(Math.toIntExact(pageable.getOffset()));
      typed.setMaxResults(pageable.getPageSize());
    }
    return typed.getResultList();
  }

  long count(ContractMeFilter filter) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<Long> query = cb.createQuery(Long.class);
    Root<ContractModel> contract = query.from(ContractModel.class);
    ContractMeCriteria criteria = ContractMeCriteria.forCount(cb, contract, filter.party());
    query
        .select(cb.count(contract))
        .where(criteria.matching(filter, query).toArray(Predicate[]::new));
    return entityManager.createQuery(query).getSingleResult();
  }
}
