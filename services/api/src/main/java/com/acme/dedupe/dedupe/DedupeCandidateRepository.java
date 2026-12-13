package com.acme.dedupe.dedupe;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface DedupeCandidateRepository extends JpaRepository<DedupeCandidate, Long> {

    Page<DedupeCandidate> findByStatusOrderByCreatedAtDesc(CandidateStatus status, Pageable pageable);

    Page<DedupeCandidate> findAllByOrderByCreatedAtDesc(Pageable pageable);

    long countByStatus(CandidateStatus status);

    long countByStatusIn(Collection<CandidateStatus> statuses);

    List<DedupeCandidate> findByBatchIdAndStatus(Long batchId, CandidateStatus status);

    boolean existsByBatchIdAndSourceProductIdAndCandidateProductId(Long batchId, Long sourceProductId,
                                                                  Long candidateProductId);

    boolean existsByBatchIdAndSourceProductIdAndCandidateProductIdIsNull(Long batchId, Long sourceProductId);

    boolean existsBySourceProductIdAndCandidateProductIdAndStatus(Long sourceProductId, Long candidateProductId,
                                                                  CandidateStatus status);

    boolean existsBySourceProductIdAndCandidateProductIdAndStatusIn(Long sourceProductId, Long candidateProductId,
                                                                     Collection<CandidateStatus> statuses);
}
