package com.acme.dedupe.dedupe;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MergeRecordRepository extends JpaRepository<MergeRecord, Long> {

    Optional<MergeRecord> findByMergedProductId(Long mergedProductId);

    List<MergeRecord> findByMasterProductId(Long masterProductId);

    Page<MergeRecord> findByMasterProductIdOrderByCreatedAtDesc(Long masterProductId, Pageable pageable);

    Page<MergeRecord> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
