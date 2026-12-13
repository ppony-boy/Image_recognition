package com.acme.dedupe.common;

import org.springframework.data.domain.Page;

import java.util.List;

public record PageResponse<T>(List<T> items, int page, int size, long total, int totalPages) {

    public static <T> PageResponse<T> of(Page<T> page, int pageNumber) {
        return new PageResponse<>(page.getContent(), pageNumber, page.getSize(), page.getTotalElements(),
                page.getTotalPages());
    }
}
