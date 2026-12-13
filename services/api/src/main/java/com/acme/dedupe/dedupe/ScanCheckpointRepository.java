package com.acme.dedupe.dedupe;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ScanCheckpointRepository extends JpaRepository<ScanCheckpoint, Long> {
}
