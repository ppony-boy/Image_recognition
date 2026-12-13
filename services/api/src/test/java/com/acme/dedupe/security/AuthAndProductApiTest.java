package com.acme.dedupe.security;

import com.acme.dedupe.support.TestDataFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AuthAndProductApiTest {

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private TestDataFactory factory;
    @Autowired
    private AppUserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        factory.cleanAll();
        userRepository.deleteAll();
        userRepository.save(AppUser.create("operator1", passwordEncoder.encode("operator-pass-1"),
                "运营一号", Role.OPERATOR));
        userRepository.save(AppUser.create("reviewer1", passwordEncoder.encode("reviewer-pass-1"),
                "审核一号", Role.REVIEWER));
    }

    @Test
    void loginReturnsTokenAndCurrentUser() {
        String token = login("operator1", "operator-pass-1");
        assertNotNull(token);

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<Map> response = rest.exchange("/api/auth/me", HttpMethod.GET, new HttpEntity<>(headers), Map.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("operator1", response.getBody().get("username"));
        assertEquals("OPERATOR", response.getBody().get("role"));
    }

    @Test
    void wrongPasswordIsRejected() {
        ResponseEntity<Map> response = rest.postForEntity("/api/auth/login",
                Map.of("username", "operator1", "password", "wrong"), Map.class);
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("BAD_CREDENTIALS", response.getBody().get("code"));
    }

    @Test
    void unauthenticatedRequestIsRejected() {
        ResponseEntity<Map> response = rest.getForEntity("/api/products", Map.class);
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    void operatorCanCreateProductWithImage() throws IOException {
        String token = login("operator1", "operator-pass-1");

        ResponseEntity<Map> created = createProduct(token, "SKU-TEST-1");
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertNotNull(created.getBody().get("id"));
        String imageUrl = (String) created.getBody().get("imageUrl");
        assertNotNull(imageUrl);
        assertTrue(imageUrl.contains("/api/files/"));
        assertEquals(7, created.getBody().get("totalStock"));

        // 主图可匿名访问
        ResponseEntity<byte[]> image = rest.getForEntity(URI.create(imageUrl).getPath(), byte[].class);
        assertEquals(HttpStatus.OK, image.getStatusCode());
        assertTrue(image.getHeaders().getContentType().toString().startsWith("image/"));

        // 列表可查到该商品
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<Map> list = rest.exchange("/api/products?page=1&size=10", HttpMethod.GET,
                new HttpEntity<>(headers), Map.class);
        assertEquals(HttpStatus.OK, list.getStatusCode());
        List<?> items = (List<?>) list.getBody().get("items");
        assertEquals(1, items.size());
    }

    @Test
    void reviewerCannotCreateProduct() throws IOException {
        String token = login("reviewer1", "reviewer-pass-1");
        ResponseEntity<Map> response = createProduct(token, "SKU-TEST-2");
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("FORBIDDEN", response.getBody().get("code"));
    }

    @Test
    void dashboardSummaryRequiresAuthentication() {
        String token = login("operator1", "operator-pass-1");
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<Map> response = rest.exchange("/api/dashboard/summary", HttpMethod.GET,
                new HttpEntity<>(headers), Map.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(0, response.getBody().get("pendingReview"));
    }

    private String login(String username, String password) {
        ResponseEntity<Map> response = rest.postForEntity("/api/auth/login",
                Map.of("username", username, "password", password), Map.class);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        return (String) response.getBody().get("token");
    }

    private ResponseEntity<Map> createProduct(String token, String skuCode) throws IOException {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(token);

        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("name", "无线蓝牙耳机 Pro");
        form.add("skuCode", skuCode);
        form.add("category", "音频");
        form.add("attributes", "{\"color\":\"黑色\"}");
        form.add("warehouseCode", "WH-SH");
        form.add("stockQuantity", "7");
        form.add("image", pngResource());

        return rest.postForEntity("/api/products", new HttpEntity<>(form, headers), Map.class);
    }

    private ByteArrayResource pngResource() throws IOException {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        byte[] bytes = out.toByteArray();
        return new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return "main.png";
            }
        };
    }
}
