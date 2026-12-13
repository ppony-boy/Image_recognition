package com.acme.dedupe.dedupe;

import com.acme.dedupe.common.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/merge-records")
@RequiredArgsConstructor
public class MergeRecordController {

    private final MergeRecordService mergeRecordService;

    @GetMapping
    public PageResponse<MergeRecordDto> list(@RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "10") int size,
                                             @RequestParam(required = false) Long masterProductId) {
        return mergeRecordService.list(page, size, masterProductId);
    }
}
