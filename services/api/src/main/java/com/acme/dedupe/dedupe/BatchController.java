package com.acme.dedupe.dedupe;

import com.acme.dedupe.common.ApiException;
import com.acme.dedupe.common.PageResponse;
import com.acme.dedupe.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/batches")
@RequiredArgsConstructor
public class BatchController {

    private final BatchService batchService;

    @PostMapping("/trigger")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public DedupeBatchDto trigger() {
        return batchService.triggerManually(CurrentUser.actorLabel());
    }

    @PostMapping("/{id}/retry")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public DedupeBatchDto retry(@PathVariable Long id) {
        return batchService.retry(id, CurrentUser.actorLabel());
    }

    @GetMapping("/{id}")
    public DedupeBatchDto get(@PathVariable Long id) {
        return batchService.get(id);
    }

    @GetMapping
    public PageResponse<DedupeBatchDto> list(@RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "10") int size) {
        return batchService.list(page, size);
    }
}
