package com.acme.dedupe.common.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 审计日志：记录操作者（或任务来源）、动作、对象、批次与时间。
 * 合并/审核等关键动作必须调用这里，保证可追溯。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository repository;
    private final ObjectMapper objectMapper;

    public void record(String actor, String action, String entityType, Object entityId, Object detail, Long batchId) {
        AuditLog entry = new AuditLog();
        entry.setActor(actor == null || actor.isBlank() ? "system" : actor);
        entry.setAction(action);
        entry.setEntityType(entityType);
        entry.setEntityId(entityId == null ? null : String.valueOf(entityId));
        entry.setDetail(toJson(detail));
        entry.setBatchId(batchId);
        entry.setCreatedAt(LocalDateTime.now());
        repository.save(entry);
    }

    private String toJson(Object detail) {
        if (detail == null) {
            return null;
        }
        if (detail instanceof String s) {
            return s;
        }
        try {
            return objectMapper.writeValueAsString(detail);
        } catch (JsonProcessingException e) {
            log.warn("failed to serialize audit detail", e);
            return String.valueOf(detail);
        }
    }
}
