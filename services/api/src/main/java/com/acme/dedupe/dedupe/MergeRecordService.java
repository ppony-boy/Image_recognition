package com.acme.dedupe.dedupe;

import com.acme.dedupe.common.PageResponse;
import com.acme.dedupe.product.ProductRepository;
import com.acme.dedupe.product.ProductService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MergeRecordService {

    private final MergeRecordRepository mergeRecordRepository;
    private final ProductRepository productRepository;
    private final ProductService productService;
    private final ObjectMapper objectMapper;

    public PageResponse<MergeRecordDto> list(int page, int size, Long masterProductId) {
        int pageIndex = Math.max(0, page - 1);
        int pageSize = Math.min(Math.max(size, 1), 100);
        var pageable = PageRequest.of(pageIndex, pageSize);
        var result = masterProductId == null
                ? mergeRecordRepository.findAllByOrderByCreatedAtDesc(pageable)
                : mergeRecordRepository.findByMasterProductIdOrderByCreatedAtDesc(masterProductId, pageable);
        return PageResponse.of(result.map(this::toDto), page);
    }

    public MergeRecordDto toDto(MergeRecord record) {
        List<Map<String, Object>> stockSummary = List.of();
        if (StringUtils.hasText(record.getStockSummary())) {
            try {
                stockSummary = objectMapper.readValue(record.getStockSummary(),
                        new TypeReference<List<Map<String, Object>>>() {
                        });
            } catch (Exception e) {
                stockSummary = List.of();
            }
        }
        return new MergeRecordDto(
                record.getId(),
                record.getMasterProductId(),
                productRepository.findById(record.getMasterProductId()).map(productService::toSummary).orElse(null),
                record.getMergedProductId(),
                productRepository.findById(record.getMergedProductId()).map(productService::toSummary).orElse(null),
                record.getBatchId(),
                record.getCandidateId(),
                record.getTriggerSource().name(),
                stockSummary,
                record.getTotalStockMoved(),
                record.getProvider(),
                record.getModelVersion(),
                record.isMock(),
                record.getOperator(),
                record.getNote(),
                record.getCreatedAt());
    }
}
