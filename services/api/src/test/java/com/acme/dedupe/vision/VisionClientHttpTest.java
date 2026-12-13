package com.acme.dedupe.vision;

import com.acme.dedupe.config.AppProperties;
import com.acme.dedupe.product.Product;
import com.acme.dedupe.product.ProductStatus;
import com.acme.dedupe.storage.StorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 通过真实 HTTP 服务校验 VisionClient 对响应结构/不可用/超时的处理。
 */
class VisionClientHttpTest {

    @Test
    void invalidResponseStructureBecomesVisionException() throws IOException {
        HttpServer server = startServer("{\"status\":\"OK\",\"provider\":\"mock\"}", 200);
        try {
            VisionClient client = clientFor(server, 2000);
            VisionException exception = assertThrows(VisionException.class,
                    () -> client.analyze(product(1L), List.of(product(2L))));
            assertEquals("VISION_RESPONSE_INVALID", exception.getCode());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void httpErrorBecomesVisionException() throws IOException {
        HttpServer server = startServer("{\"status\":\"FAILED\",\"failureReason\":\"model not configured\"}", 503);
        try {
            VisionClient client = clientFor(server, 2000);
            VisionException exception = assertThrows(VisionException.class,
                    () -> client.analyze(product(1L), List.of(product(2L))));
            assertEquals("VISION_HTTP_503", exception.getCode());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void connectionRefusedBecomesVisionUnavailable() throws IOException {
        int port;
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        AppProperties properties = new AppProperties();
        properties.getVision().setBaseUrl("http://127.0.0.1:" + port);
        properties.getVision().setTimeoutMs(500);
        VisionClient client = new VisionClient(properties, new NoopStorage(), new ObjectMapper());

        VisionException exception = assertThrows(VisionException.class,
                () -> client.analyze(product(1L), List.of(product(2L))));
        assertEquals("VISION_UNAVAILABLE", exception.getCode());
    }

    private VisionClient clientFor(HttpServer server, int timeoutMs) {
        AppProperties properties = new AppProperties();
        properties.getVision().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.getVision().setTimeoutMs(timeoutMs);
        return new VisionClient(properties, new NoopStorage(), new ObjectMapper());
    }

    private HttpServer startServer(String body, int status) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/analyze", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return server;
    }

    private Product product(Long id) {
        Product product = new Product();
        product.setId(id);
        product.setName("测试耳机");
        product.setSkuCode("SKU-1");
        product.setStatus(ProductStatus.ACTIVE);
        product.setCreatedAt(LocalDateTime.of(2026, 1, 1, 0, 0));
        product.setUpdatedAt(LocalDateTime.of(2026, 1, 1, 0, 0));
        return product;
    }

    private static class NoopStorage implements StorageService {
        @Override
        public String store(byte[] data, String extension, String contentType) {
            return "test";
        }

        @Override
        public String urlForKey(String key) {
            return null;
        }

        @Override
        public Optional<Resource> load(String key) {
            return Optional.empty();
        }

        @Override
        public String provider() {
            return "noop";
        }
    }
}
