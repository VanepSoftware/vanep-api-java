package br.com.vanep.proposal.repository;

import br.com.vanep.proposal.model.ProposalAdjustmentModel;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ProposalAdjustmentRepository extends JpaRepository<ProposalAdjustmentModel, Long> {
  Optional<ProposalAdjustmentModel> findTopByProposalIdOrderByCreatedAtDescIdDesc(Long proposalId);

  boolean existsByProposalIdAndAnsweredAtIsNull(Long proposalId);

  List<ProposalAdjustmentModel> findByProposalIdInOrderByCreatedAtAscIdAsc(
      Collection<Long> proposalIds);

  List<ProposalAdjustmentModel> findByProposalIdInAndAnsweredAtIsNullOrderByCreatedAtAscIdAsc(
      Collection<Long> proposalIds);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      """
      update ProposalAdjustmentModel adjustment set adjustment.answeredAt = :now
      where adjustment.proposalId = :proposalId and adjustment.answeredAt is null
      """)
  int answerPending(Long proposalId, Instant now);
}
