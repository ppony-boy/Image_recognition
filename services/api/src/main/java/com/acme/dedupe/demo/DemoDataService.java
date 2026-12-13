package com.acme.dedupe.demo;

import com.acme.dedupe.common.ApiException;
import com.acme.dedupe.common.audit.AuditService;
import com.acme.dedupe.config.AppProperties;
import com.acme.dedupe.dedupe.BatchStatus;
import com.acme.dedupe.dedupe.DedupeBatchRepository;
import com.acme.dedupe.product.Product;
import com.acme.dedupe.product.ProductRepository;
import com.acme.dedupe.product.ProductService;
import com.acme.dedupe.security.CurrentUser;
import com.acme.dedupe.vision.VisionClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 演示数据服务：基础目录（约 100 条互不重复的商品）、一键写入相似数据、一键还原。
 *
 * 设计要点：
 * - SKU 编码每条商品记录唯一，因此重复录入的副本必须有不同 SKU，不能靠 SKU 判定重复；
 * - 商品条码代表同一个实物，副本共享同一条码，是 Java 业务校验与 mock 识别的主要依据；
 * - 基础目录内部不含重复条码，因此首次比对不会产生任何自动合并；
 * - “添加模拟数据”会写入若干组共享条码的副本，作为演示自动合并/人工审核的素材；
 * - “还原”清空商品、候选、批次、合并记录与审计，再重建基础目录，回到初始状态。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemoDataService {

    private static final String DEFAULT_WAREHOUSE = "WH-SH";

    /**
     * 演示基础目录的商品型号：每个型号对应一张独立的型号主图（services/api/demo-images/*.jpg），
     * 保证商品名称与图片内容一致，不再按品类循环复用无关图片。
     */
    private record Model(String name, String slug, String category, String color, String capacity) {
    }

    private static final List<Model> MODELS = List.of(
            new Model("无线蓝牙耳机", "earphone-pro", "音频", "黑色", "800mAh"),
            new Model("运动蓝牙耳机", "earphone-sport", "音频", "黑色", "600mAh"),
            new Model("降噪耳机", "earphone-white", "音频", "白色", "900mAh"),
            new Model("颈挂式耳机", "earphone-neckband", "音频", "黑色", "500mAh"),
            new Model("机械键盘", "keyboard-k8", "外设", "黑色", null),
            new Model("无线鼠标", "mouse-m3", "外设", "黑色", null),
            new Model("游戏手柄", "gamepad", "外设", "黑色", null),
            new Model("USB 集线器", "usb-hub", "外设", "黑色", null),
            new Model("304 不锈钢保温杯", "thermos-cup", "家居", "银灰", "500ml"),
            new Model("陶瓷马克杯", "mug", "家居", "白色", "400ml"),
            new Model("收纳箱", "storage-box", "家居", "米白", "45L"),
            new Model("抱枕", "pillow", "家居", "白色", null),
            new Model("空气炸锅", "air-fryer-5l", "厨电", "黑色", "5L"),
            new Model("电煮锅", "electric-cooker", "厨电", "白色", "2L"),
            new Model("多功能料理锅", "multi-cooker", "厨电", "灰色", "4L"),
            new Model("纯棉 T 恤", "tshirt-white", "服饰", "白色", null),
            new Model("休闲卫衣", "hoodie", "服饰", "浅灰", null),
            new Model("棒球帽", "cap", "服饰", "黑色", null),
            new Model("便携榨汁杯", "juicer-cup", "小家电", "白色", "350ml"),
            new Model("手持挂烫机", "garment-steamer", "小家电", "白色", null),
            new Model("电动牙刷", "electric-toothbrush", "小家电", "白色", null));

    /** 每个型号的规格版本，用于生成 100 条左右的目录数据（同型号不同规格使用不同背景/构图的主图）。 */
    private static final String[] SPECS = {"标准版", "升级版", "2026 款", "轻量版", "经典款"};

    private static final String[] WAREHOUSES = {"WH-SH", "WH-BJ", "WH-GZ", "WH-SZ", "WH-CD"};

    private final ProductService productService;
    private final ProductRepository productRepository;
    private final DedupeBatchRepository batchRepository;
    private final JdbcTemplate jdbcTemplate;
    private final VisionClient visionClient;
    private final AppProperties properties;
    private final AuditService auditService;

    /** 基础目录：约 100 条商品，条码互不重复，SKU 唯一，主图与商品型号一一对应。 */
    @Transactional
    public int ensureBaseCatalog() {
        long existing = productRepository.count();
        if (existing > 0) {
            return 0;
        }
        int created = 0;
        int sequence = 0;
        for (int specIndex = 0; specIndex < SPECS.length; specIndex++) {
            String spec = SPECS[specIndex];
            for (Model model : MODELS) {
                if (created >= 100) {
                    break;
                }
                sequence++;
                String name = model.name() + " " + spec;
                String sku = "SKU-" + categoryCode(model.category()) + "-" + String.format("%03d", sequence);
                String barcode = barcodeFor(sequence);
                Map<String, Object> attributes = new LinkedHashMap<>();
                attributes.put("color", model.color());
                if (model.capacity() != null) {
                    attributes.put("capacity", model.capacity());
                }
                DemoImage image = loadImage(model.slug());
                // 同一型号的不同规格使用不同视角/缩放的主图，减少目录内图片重复
                byte[] variant = DemoImages.catalogVariant(image.bytes(), specIndex, sequence);
                LocalDateTime createdAt = LocalDateTime.of(2026, 1, 1, 9, 0)
                        .plusDays(sequence * 3L)
                        .plusMinutes(sequence * 7L);
                productService.createForSeed(name, sku, barcode, model.category(), attributes, createdAt,
                        WAREHOUSES[sequence % WAREHOUSES.length], 5 + (sequence * 13) % 41,
                        variant, "image/jpeg", "seed:system");
                created++;
            }
            if (created >= 100) {
                break;
            }
        }
        log.info("base catalog created: {} products across {} models", created, MODELS.size());
        return created;
    }

    /**
     * 写入相似数据：从基础目录随机挑选商品，生成共享条码的副本。
     * 其中大部分为“同名同条码同规格”（可自动合并），少量为条码冲突/缺失/规格冲突（转人工）。
     */
    @Transactional
    public DemoResult addSimilar(int count) {
        int wanted = Math.min(Math.max(count, 1), 40);
        List<Product> catalog = productRepository.findAll().stream()
                .filter(p -> p.getBarcode() != null && p.getStatus() == com.acme.dedupe.product.ProductStatus.ACTIVE)
                .toList();
        if (catalog.isEmpty()) {
            ensureBaseCatalog();
            catalog = productRepository.findAll().stream()
                    .filter(p -> p.getBarcode() != null && p.getStatus() == com.acme.dedupe.product.ProductStatus.ACTIVE)
                    .toList();
        }
        if (catalog.isEmpty()) {
            return new DemoResult(0, 0, 0, "基础目录为空，请先写入基础数据");
        }

        ThreadLocalRandom random = ThreadLocalRandom.current();
        String actor = CurrentUser.actorLabel();
        int created = 0;
        int autoEligible = 0;
        int manual = 0;
        List<Long> touched = new ArrayList<>();
        // 需要人工比对的条目会换成“同品类不同款式”的主图，优先从有备选款式的型号里取源商品
        List<Product> manualPool = catalog.stream()
                .filter(p -> altImagePath(slugFor(p)) != null)
                .toList();
        for (int i = 0; i < wanted; i++) {
            int scenario = random.nextInt(100);
            boolean needsDifferentStyle = scenario >= 62;
            List<Product> pool = needsDifferentStyle && !manualPool.isEmpty() ? manualPool : catalog;
            Product source = pool.get(random.nextInt(pool.size()));
            String duplicateSku = "SKU-DUP-" + System.currentTimeMillis() % 100000 + "-" + (i + 1) + "-" + random.nextInt(900, 999);
            String name = source.getName();
            String barcode = source.getBarcode();
            Map<String, Object> attributes = new LinkedHashMap<>(productService.readAttributes(source.getAttributesJson()));
            boolean autoMergeable;

            if (scenario < 62) {
                // 同名同条码同规格：换背景/换光线的正常补拍图，可自动合并
                autoMergeable = true;
                autoEligible++;
            } else if (scenario < 78) {
                // 同名但条码不同：可能是不同批次/包装 → 转人工
                barcode = barcodeFor(900000 + random.nextInt(99999));
                autoMergeable = false;
                manual++;
            } else if (scenario < 90) {
                // 条码缺失：录入不完整 → 转人工
                barcode = null;
                autoMergeable = false;
                manual++;
            } else {
                // 同条码但外观明显不同（换个款式/配色）：需要人工确认是否同一 SKU
                autoMergeable = false;
                manual++;
            }

            LocalDateTime createdAt = LocalDateTime.now().minusMinutes(random.nextInt(1, 180));
            String slug = slugFor(source);
            DemoImage image = loadImage(slug);
            if (!autoMergeable) {
                // 人工比对场景：换成同品类另一种款式/配色的主图，模拟“像但不是同一款”
                DemoImage alt = loadAltImage(slug);
                if (alt.bytes().length > 0) {
                    image = alt;
                }
            }
            // 再叠加“换背景 + 换光线 + 换角度 + 噪点/虚化”的重拍效果
            byte[] variant = DemoImages.similarVariant(image.bytes(), specIndexOf(source.getName()),
                    System.nanoTime() ^ (long) (i + 1) * 1_000_003L);
            Product saved = productService.createForSeed(name, duplicateSku, barcode, source.getCategory(),
                    attributes, createdAt, WAREHOUSES[random.nextInt(WAREHOUSES.length)],
                    random.nextInt(1, 9), variant, "image/jpeg", actor);
            touched.add(saved.getId());
            created++;
            log.debug("demo duplicate {} created for product {} (autoEligible={})",
                    saved.getId(), source.getId(), autoMergeable);
        }
        auditService.record(actor, "DEMO_SIMILAR_DATA_ADDED", "product", null,
                Map.of("created", created, "autoEligible", autoEligible, "manualReview", manual,
                        "productIds", touched), null);
        log.info("demo similar data added: {} items (autoEligible={}, manual={})", created, autoEligible, manual);
        indexActiveProducts();
        return new DemoResult(created, autoEligible, manual,
                "已写入 " + created + " 条相似商品：同条码的补拍图约 " + autoEligible + " 条可自动合并；"
                        + "条码缺失/冲突及换了款式的 " + manual + " 条会进入人工审核（主图已换成同品类另一款式，便于人工辨别）");
    }

    /** 还原：清空业务数据并重建基础目录，回到“写入相似数据之前”的状态。 */
    @Transactional
    public DemoResult reset() {
        // 批次运行中禁止还原：否则正在处理的候选/商品会被删掉，产生并发写冲突
        if (batchRepository.existsByStatusIn(List.of(BatchStatus.PENDING, BatchStatus.RUNNING))) {
            throw ApiException.conflict("BATCH_RUNNING", "比对任务正在运行，请等待结束后再还原数据");
        }
        String actor = CurrentUser.actorLabel();
        // 注意顺序：先删引用表，避免外键约束失败
        jdbcTemplate.update("delete from audit_log");
        jdbcTemplate.update("delete from merge_record");
        jdbcTemplate.update("delete from dedupe_candidate");
        jdbcTemplate.update("delete from dedupe_batch");
        jdbcTemplate.update("delete from product_stock");
        // product 存在自引用外键（canonical_product_id），先断开引用再删除
        jdbcTemplate.update("update product set canonical_product_id = null, status = 'ACTIVE'");
        jdbcTemplate.update("delete from product");
        jdbcTemplate.update("update scan_checkpoint set last_updated_at = ?, last_product_id = 0 where id = 1",
                Timestamp.valueOf(LocalDateTime.of(1970, 1, 1, 0, 0)));
        int created = ensureBaseCatalog();
        auditService.record(actor, "DEMO_DATA_RESET", "product", null,
                Map.of("restoredProducts", created), null);
        log.info("demo data reset: base catalog restored with {} products", created);
        indexActiveProducts();
        return new DemoResult(created, 0, 0, "已还原到初始状态，重建基础商品 " + created + " 条");
    }

    /** 把当前活跃商品的主图写入视觉向量索引，供批次做外观召回；向量服务不可用时自动跳过。 */
    private void indexActiveProducts() {
        try {
            List<Product> products = productRepository.findAll().stream()
                    .filter(product -> product.getStatus() == com.acme.dedupe.product.ProductStatus.ACTIVE)
                    .toList();
            visionClient.indexProducts(products);
        } catch (RuntimeException e) {
            log.warn("index products into vector store failed: {}", e.getMessage());
        }
    }

    private int specIndexOf(String name) {
        if (name != null) {
            for (int i = 0; i < SPECS.length; i++) {
                if (name.endsWith(SPECS[i])) {
                    return i;
                }
            }
        }
        return 0;
    }

    private String slugFor(Product product) {
        String name = product.getName() == null ? "" : product.getName();
        for (Model model : MODELS) {
            if (name.startsWith(model.name())) {
                return model.slug();
            }
        }
        for (Model model : MODELS) {
            if (model.category().equals(product.getCategory())) {
                return model.slug();
            }
        }
        return "earphone-pro";
    }

    private static String categoryCode(String category) {
        return switch (category) {
            case "音频" -> "AUD";
            case "外设" -> "PER";
            case "家居" -> "HOM";
            case "厨电" -> "KIT";
            case "服饰" -> "APP";
            default -> "SML";
        };
    }

    /** 13 位演示条码（69 开头），仅用于本地演示数据。 */
    private static String barcodeFor(int sequence) {
        long base = 6900000000000L + sequence * 137L;
        return String.valueOf(base);
    }

    private DemoImage loadImage(String slug) {
        Path dir = Path.of(properties.getSeed().getImageDir());
        for (String extension : List.of("jpg", "jpeg", "png")) {
            Path path = dir.resolve(slug + "." + extension);
            try {
                if (Files.isRegularFile(path)) {
                    String contentType = "png".equals(extension.toLowerCase(Locale.ROOT)) ? "image/png" : "image/jpeg";
                    return new DemoImage(Files.readAllBytes(path), contentType);
                }
            } catch (Exception e) {
                log.warn("failed to read demo image {}: {}", path, e.getMessage());
            }
        }
        return new DemoImage(new byte[0], "image/jpeg");
    }

    private DemoImage loadAltImage(String slug) {
        Path path = altImagePath(slug);
        if (path == null) {
            return new DemoImage(new byte[0], "image/jpeg");
        }
        try {
            String contentType = path.toString().toLowerCase(Locale.ROOT).endsWith(".png") ? "image/png" : "image/jpeg";
            return new DemoImage(Files.readAllBytes(path), contentType);
        } catch (Exception e) {
            log.warn("failed to read demo alt image {}: {}", path, e.getMessage());
            return new DemoImage(new byte[0], "image/jpeg");
        }
    }

    private Path altImagePath(String slug) {
        Path dir = Path.of(properties.getSeed().getImageDir());
        for (String extension : List.of("jpg", "jpeg", "png")) {
            Path path = dir.resolve(slug + "-alt." + extension);
            if (Files.isRegularFile(path)) {
                return path;
            }
        }
        return null;
    }

    private record DemoImage(byte[] bytes, String contentType) {
    }

    public record DemoResult(int created, int autoEligible, int manualReview, String message) {
    }
}
