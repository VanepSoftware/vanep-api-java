package br.com.vanep.clientlookup.repository;

import br.com.vanep.client.model.ClientModel;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Root;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

@Repository
public class ClientSearchQueryRepository {

  private static final String USER = "user";

  private final EntityManager entityManager;

  public ClientSearchQueryRepository(EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  public Page<ClientModel> findPage(ClientSearchFilter filter, Pageable pageable) {
    return PageableExecutionUtils.getPage(
        findContent(filter, pageable), pageable, () -> count(filter));
  }

  List<ClientModel> findContent(ClientSearchFilter filter, Pageable pageable) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<ClientModel> query = cb.createQuery(ClientModel.class);
    Root<ClientModel> client = query.from(ClientModel.class);
    From<?, ?> user = (From<?, ?>) client.fetch(USER);
    ClientSearchCriteria criteria = new ClientSearchCriteria(cb, query, client, user);
    query.select(client).where(criteria.matching(filter)).orderBy(criteria.newestFirst());
    return entityManager
        .createQuery(query)
        .setFirstResult(Math.toIntExact(pageable.getOffset()))
        .setMaxResults(pageable.getPageSize())
        .getResultList();
  }

  long count(ClientSearchFilter filter) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<Long> query = cb.createQuery(Long.class);
    Root<ClientModel> client = query.from(ClientModel.class);
    ClientSearchCriteria criteria = new ClientSearchCriteria(cb, query, client, client.join(USER));
    query.select(cb.count(client)).where(criteria.matching(filter));
    return entityManager.createQuery(query).getSingleResult();
  }
}
