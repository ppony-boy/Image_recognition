package com.acme.dedupe.config;

import com.acme.dedupe.dedupe.BatchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 月度调度：cron 通过 app.batch.cron（APP_BATCH_CRON）配置，默认每月 1 日 03:00。
 * 也可通过 POST /api/batches/trigger 手动触发，方便开发验证。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.batch.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class MonthlyBatchScheduler {

    private final BatchService batchService;

    public MonthlyBatchScheduler(BatchService batchService) {
        this.batchService = batchService;
    }

    @Scheduled(cron = "${app.batch.cron}")
    public void runMonthly() {
        try {
            var batch = batchService.triggerScheduled();
            log.info("scheduled dedupe batch created: {}", batch.batchNo());
        } catch (Exception e) {
            log.error("scheduled dedupe batch failed to start", e);
        }
    }
}
