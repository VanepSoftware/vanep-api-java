package br.com.vanep.contract.repository;

import br.com.vanep.contract.model.ContractModel;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

// The contract has no JPA association to its document (the foreign key lives on the document), so
// the filters run on a hand-built query with an explicit left join.
@Repository
public class ContractAdminQueryRepository {

  private final EntityManager entityManager;

  public ContractAdminQueryRepository(EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  public Page<ContractModel> findPage(
      ContractAdminFilter filter, Sort.Direction activityDirection, Pageable pageable) {
    List<ContractModel> content = findContent(filter, activityDirection, pageable);
    return PageableExecutionUtils.getPage(content, pageable, () -> count(filter));
  }

  List<ContractModel> findContent(
      ContractAdminFilter filter, Sort.Direction activityDirection, Pageable pageable) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<ContractModel> query = cb.createQuery(ContractModel.class);
    Root<ContractModel> contract = query.from(ContractModel.class);
    ContractAdminCriteria criteria = ContractAdminCriteria.forPage(cb, contract);
    query
        .select(contract)
        .where(criteria.matching(filter).toArray(Predicate[]::new))
        .orderBy(criteria.orderedByLastActivity(activityDirection));
    TypedQuery<ContractModel> typed = entityManager.createQuery(query);
    if (pageable.isPaged()) {
      typed.setFirstResult(Math.toIntExact(pageable.getOffset()));
      typed.setMaxResults(pageable.getPageSize());
    }
    return typed.getResultList();
  }

  long count(ContractAdminFilter filter) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<Long> query = cb.createQuery(Long.class);
    Root<ContractModel> contract = query.from(ContractModel.class);
    ContractAdminCriteria criteria = ContractAdminCriteria.forCount(cb, contract);
    query.select(cb.count(contract)).where(criteria.matching(filter).toArray(Predicate[]::new));
    return entityManager.createQuery(query).getSingleResult();
  }
}
