package com.acme.dedupe.dedupe;

import com.acme.dedupe.common.ApiException;
import com.acme.dedupe.common.PageResponse;
import com.acme.dedupe.common.audit.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class BatchService {

    private static final DateTimeFormatter BATCH_NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final DedupeBatchRepository batchRepository;
    private final ScanCheckpointRepository checkpointRepository;
    private final BatchRunner batchRunner;
    private final AuditService auditService;

    public DedupeBatchDto triggerManually(String actor) {
        return start(TriggerType.MANUAL, actor, null);
    }

    public DedupeBatchDto triggerScheduled() {
        return start(TriggerType.SCHEDULED, "system:scheduler", null);
    }

    public DedupeBatchDto retry(Long batchId, String actor) {
        DedupeBatch original = batchRepository.findById(batchId)
                .orElseThrow(() -> ApiException.notFound("BATCH_NOT_FOUND", "批次不存在: " + batchId));
        if (original.getStatus() == BatchStatus.RUNNING || original.getStatus() == BatchStatus.PENDING) {
            throw ApiException.conflict("BATCH_RUNNING", "该批次仍在执行中，无法重试");
        }
        if (original.getStatus() == BatchStatus.SUCCEEDED) {
            throw ApiException.badRequest("BATCH_NOT_RETRYABLE", "该批次已成功完成，无需重试");
        }
        return start(TriggerType.RETRY, actor, original);
    }

    private DedupeBatchDto start(TriggerType triggerType, String actor, DedupeBatch retryOf) {
        if (batchRepository.existsByStatusIn(java.util.List.of(BatchStatus.RUNNING, BatchStatus.PENDING))) {
            throw ApiException.conflict("BATCH_RUNNING", "已有比对任务正在执行，请稍后再试");
        }
        ScanCheckpoint checkpoint = checkpointRepository.findById(1L).orElse(null);

        LocalDateTime startCursor;
        Long startProductId;
        if (retryOf != null) {
            // 重试从原批次的起始检查点开始，覆盖上次失败/中断的商品
            startCursor = retryOf.getStartCheckpointUpdatedAt();
            startProductId = retryOf.getStartCheckpointProductId();
        } else if (checkpoint != null) {
            startCursor = checkpoint.getLastUpdatedAt();
            startProductId = checkpoint.getLastProductId();
        } else {
            startCursor = null;
            startProductId = null;
        }

        DedupeBatch batch = new DedupeBatch();
        batch.setBatchNo(nextBatchNo());
        batch.setStatus(BatchStatus.PENDING);
        batch.setTriggerType(triggerType);
        batch.setRetryOfBatchId(retryOf == null ? null : retryOf.getId());
        batch.setStartCheckpointUpdatedAt(startCursor);
        batch.setStartCheckpointProductId(startProductId);
        batch.setCheckpointUpdatedAt(startCursor);
        batch.setCheckpointProductId(startProductId);
        batch.setTriggeredBy(actor);
        batch.setCreatedAt(LocalDateTime.now());
        DedupeBatch saved = batchRepository.save(batch);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("triggerType", triggerType.name());
        detail.put("retryOfBatchId", saved.getRetryOfBatchId());
        detail.put("startCheckpointUpdatedAt", startCursor == null ? null : startCursor.toString());
        detail.put("startCheckpointProductId", startProductId);
        auditService.record(actor, "BATCH_STARTED", "dedupe_batch", saved.getId(), detail, saved.getId());

        batchRunner.runAsync(saved.getId());
        return DedupeBatchDto.from(saved);
    }

    public DedupeBatchDto get(Long id) {
        return DedupeBatchDto.from(batchRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("BATCH_NOT_FOUND", "批次不存在: " + id)));
    }

    public PageResponse<DedupeBatchDto> list(int page, int size) {
        int pageIndex = Math.max(0, page - 1);
        int pageSize = Math.min(Math.max(size, 1), 100);
        return PageResponse.of(batchRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(pageIndex, pageSize))
                .map(DedupeBatchDto::from), page);
    }

    private String nextBatchNo() {
        String suffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);
        return "MB-" + LocalDateTime.now().format(BATCH_NO_FORMAT) + "-" + suffix;
    }
}
