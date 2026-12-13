package com.acme.dedupe.product;

import com.acme.dedupe.common.PageResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    public PageResponse<ProductDto> list(@RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) String status,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "10") int size) {
        return productService.search(keyword, status, page, size);
    }

    @GetMapping("/{id}")
    public ProductDto get(@PathVariable Long id) {
        return productService.get(id);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public ProductDto create(@RequestParam String name,
                             @RequestParam(required = false) String skuCode,
                             @RequestParam(required = false) String barcode,
                             @RequestParam(required = false) String category,
                             @RequestParam(required = false) String attributes,
                             @RequestParam(required = false) String warehouseCode,
                             @RequestParam(required = false) Integer stockQuantity,
                             @RequestParam(required = false) MultipartFile image) {
        return productService.create(name, skuCode, barcode, category, attributes, warehouseCode, stockQuantity, image);
    }

    @PostMapping(value = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public ProductDto replaceImage(@PathVariable Long id, @RequestParam MultipartFile image) {
        return productService.replaceImage(id, image);
    }
}
