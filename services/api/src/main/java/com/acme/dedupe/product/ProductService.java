package com.acme.dedupe.product;

import com.acme.dedupe.common.ApiException;
import com.acme.dedupe.common.PageResponse;
import com.acme.dedupe.security.CurrentUser;
import com.acme.dedupe.storage.StorageService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductService {

    private static final Set<String> ALLOWED_IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final String DEFAULT_WAREHOUSE = "DEFAULT";

    private final ProductRepository productRepository;
    private final ProductStockRepository stockRepository;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;

    public PageResponse<ProductDto> search(String keyword, String status, int page, int size) {
        int pageIndex = Math.max(0, page - 1);
        int pageSize = Math.min(Math.max(size, 1), 100);
        Pageable pageable = PageRequest.of(pageIndex, pageSize);
        String like = StringUtils.hasText(keyword) ? "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%" : null;
        Page<Product> result;
        if (!StringUtils.hasText(status)) {
            result = productRepository.searchAll(like, pageable);
        } else {
            ProductStatus parsed;
            try {
                parsed = ProductStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("INVALID_STATUS", "未知的商品状态: " + status);
            }
            result = productRepository.searchByStatus(like, parsed, pageable);
        }
        return PageResponse.of(result.map(this::toDto), page);
    }

    public ProductDto get(Long id) {
        return toDto(requireProduct(id));
    }

    public Product requireProduct(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("PRODUCT_NOT_FOUND", "商品不存在: " + id));
    }

    @Transactional
    public ProductDto create(String name, String skuCode, String barcode, String category, String attributes,
                             String warehouseCode, Integer stockQuantity, MultipartFile image) {
        String normalizedName = requireName(name);
        String normalizedSku = normalizeSku(skuCode);
        String normalizedBarcode = normalizeBarcode(barcode);
        Map<String, Object> attributeMap = parseAttributes(attributes);
        String normalizedWarehouse = StringUtils.hasText(warehouseCode) ? warehouseCode.trim() : DEFAULT_WAREHOUSE;
        int quantity = stockQuantity == null ? 0 : stockQuantity;
        if (quantity < 0) {
            throw ApiException.badRequest("INVALID_STOCK", "库存数量不能为负数");
        }
        if (normalizedSku != null && productRepository.existsBySkuCode(normalizedSku)) {
            throw ApiException.conflict("SKU_ALREADY_EXISTS", "SKU 编码已存在，同一 SKU 编码只能对应一条商品记录: " + normalizedSku);
        }

        Product product = new Product();
        product.setName(normalizedName);
        product.setSkuCode(normalizedSku);
        product.setBarcode(normalizedBarcode);
        product.setCategory(StringUtils.hasText(category) ? category.trim() : null);
        product.setAttributesJson(writeAttributes(attributeMap));
        product.setStatus(ProductStatus.ACTIVE);
        product.setCreatedBy(CurrentUser.actorLabel());
        product.setCreatedAt(LocalDateTime.now());
        product.setUpdatedAt(LocalDateTime.now());

        applyImage(product, image);

        Product saved = productRepository.save(product);
        stockRepository.save(ProductStock.of(saved.getId(), normalizedWarehouse, quantity));
        log.info("created product id={} sku={} by {}", saved.getId(), normalizedSku, product.getCreatedBy());
        return toDto(saved);
    }

    @Transactional
    public ProductDto replaceImage(Long id, MultipartFile image) {
        Product product = requireProduct(id);
        applyImage(product, image);
        return toDto(productRepository.save(product));
    }

    /**
     * 供演示数据初始化使用：允许指定创建时间，以便演示“最早创建商品作为主商品”。
     */
    @Transactional
    public Product createForSeed(String name, String skuCode, String barcode, String category,
                                 Map<String, Object> attributes, LocalDateTime createdAt, String warehouseCode,
                                 int quantity, byte[] imageBytes, String imageContentType, String createdBy) {
        Product product = new Product();
        product.setName(name);
        product.setSkuCode(normalizeSku(skuCode));
        product.setBarcode(normalizeBarcode(barcode));
        product.setCategory(category);
        product.setAttributesJson(writeAttributes(attributes));
        product.setStatus(ProductStatus.ACTIVE);
        product.setCreatedBy(createdBy);
        product.setCreatedAt(createdAt);
        // 演示数据：created_at 回溯用于展示“最早创建为主商品”，updated_at 取当前时间，
        // 以便首次/下一次增量任务能扫描到这些演示商品（真实创建走 create 方法，两者一致）
        product.setUpdatedAt(LocalDateTime.now());
        if (imageBytes != null && imageBytes.length > 0) {
            String extension = extensionFor(imageContentType);
            String key = storageService.store(imageBytes, extension, imageContentType);
            product.setImageObjectKey(key);
            product.setImageContentType(imageContentType);
        }
        Product saved = productRepository.save(product);
        stockRepository.save(ProductStock.of(saved.getId(), warehouseCode, quantity));
        return saved;
    }

    public ProductSummary toSummary(Product product) {
        List<ProductStock> stocks = stockRepository.findByProductIdOrderByWarehouseCodeAsc(product.getId());
        int total = stocks.stream().filter(s -> !s.isMoved()).mapToInt(ProductStock::getQuantity).sum();
        return new ProductSummary(
                product.getId(),
                product.getName(),
                product.getSkuCode(),
                product.getBarcode(),
                product.getCategory(),
                readAttributes(product.getAttributesJson()),
                imageUrl(product),
                total,
                product.getCreatedAt(),
                product.getStatus().name(),
                product.getCanonicalProductId());
    }

    public ProductDto toDto(Product product) {
        List<ProductStock> stocks = stockRepository.findByProductIdOrderByWarehouseCodeAsc(product.getId());
        List<ProductDto.StockDto> stockDtos = stocks.stream()
                .map(s -> new ProductDto.StockDto(s.getId(), s.getWarehouseCode(), s.getQuantity(),
                        s.getMovedToProductId(), s.getMovedAt()))
                .toList();
        int total = stocks.stream().filter(s -> !s.isMoved()).mapToInt(ProductStock::getQuantity).sum();
        return new ProductDto(
                product.getId(),
                product.getName(),
                product.getSkuCode(),
                product.getBarcode(),
                product.getCategory(),
                readAttributes(product.getAttributesJson()),
                imageUrl(product),
                product.getStatus().name(),
                product.getCanonicalProductId(),
                product.getMergedAt(),
                product.getCreatedBy(),
                product.getCreatedAt(),
                product.getUpdatedAt(),
                stockDtos,
                total);
    }

    private String imageUrl(Product product) {
        if (!StringUtils.hasText(product.getImageObjectKey())) {
            return null;
        }
        return storageService.urlForKey(product.getImageObjectKey());
    }

    private void applyImage(Product product, MultipartFile image) {
        if (image == null || image.isEmpty()) {
            return;
        }
        String contentType = image.getContentType() == null ? "" : image.getContentType().toLowerCase(Locale.ROOT);
        if (!ALLOWED_IMAGE_TYPES.contains(contentType)) {
            throw ApiException.badRequest("INVALID_IMAGE_TYPE", "主图仅支持 JPEG/PNG/WEBP");
        }
        if (image.getSize() > MAX_IMAGE_BYTES) {
            throw ApiException.badRequest("IMAGE_TOO_LARGE", "主图大小不能超过 5MB");
        }
        try {
            String key = storageService.store(image.getBytes(), extensionFor(contentType), contentType);
            product.setImageObjectKey(key);
            product.setImageContentType(contentType);
        } catch (IOException e) {
            throw new IllegalStateException("读取上传图片失败", e);
        }
    }

    private String extensionFor(String contentType) {
        return switch (contentType) {
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            default -> "jpg";
        };
    }

    private String requireName(String name) {
        if (!StringUtils.hasText(name)) {
            throw ApiException.badRequest("NAME_REQUIRED", "商品名称不能为空");
        }
        String trimmed = name.trim();
        if (trimmed.length() > 200) {
            throw ApiException.badRequest("NAME_TOO_LONG", "商品名称不能超过 200 字符");
        }
        return trimmed;
    }

    private String normalizeSku(String skuCode) {
        if (!StringUtils.hasText(skuCode)) {
            return null;
        }
        String trimmed = skuCode.trim();
        if (trimmed.length() > 100) {
            throw ApiException.badRequest("SKU_TOO_LONG", "SKU 编码不能超过 100 字符");
        }
        return trimmed;
    }

    private String normalizeBarcode(String barcode) {
        if (!StringUtils.hasText(barcode)) {
            return null;
        }
        String trimmed = barcode.trim();
        if (trimmed.length() > 64) {
            throw ApiException.badRequest("BARCODE_TOO_LONG", "商品条码不能超过 64 字符");
        }
        return trimmed;
    }

    public Map<String, Object> parseAttributes(String attributes) {
        if (!StringUtils.hasText(attributes)) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(attributes, new TypeReference<LinkedHashMap<String, Object>>() {
            });
            return parsed == null ? Map.of() : parsed;
        } catch (Exception e) {
            throw ApiException.badRequest("INVALID_ATTRIBUTES", "商品属性必须是合法的 JSON 对象");
        }
    }

    public String writeAttributes(Map<String, Object> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(attributes);
        } catch (Exception e) {
            throw ApiException.badRequest("INVALID_ATTRIBUTES", "商品属性无法序列化");
        }
    }

    public Map<String, Object> readAttributes(String json) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            log.warn("cannot parse attributes json: {}", json);
            return Map.of();
        }
    }
}
