package com.acme.dedupe.config;

import com.acme.dedupe.demo.DemoDataService;
import com.acme.dedupe.security.AppUser;
import com.acme.dedupe.security.AppUserRepository;
import com.acme.dedupe.security.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 开发环境初始化：创建账号与演示基础目录。
 *
 * - 账号密码来自环境变量（APP_SEED_*_PASSWORD），不写死在代码里；生产可通过 APP_SEED_ENABLED=false 关闭。
 * - 基础目录由 {@link DemoDataService#ensureBaseCatalog()} 生成（约 100 条，条码互不重复），商品表非空时跳过。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AppDataSeeder implements ApplicationRunner {

    private final AppProperties properties;
    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final DemoDataService demoDataService;

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.getSeed().isEnabled()) {
            log.info("seed disabled (APP_SEED_ENABLED=false)");
            return;
        }
        seedUsers();
        if (properties.getSeed().isDemoData()) {
            demoDataService.ensureBaseCatalog();
        }
    }

    private void seedUsers() {
        AppProperties.Seed seed = properties.getSeed();
        createIfAbsent(seed.getAdminUsername(), seed.getAdminPassword(), "系统管理员", Role.ADMIN);
        createIfAbsent(seed.getOperatorUsername(), seed.getOperatorPassword(), "运营人员", Role.OPERATOR);
        createIfAbsent(seed.getReviewerUsername(), seed.getReviewerPassword(), "审核人员", Role.REVIEWER);
    }

    private void createIfAbsent(String username, String rawPassword, String displayName, Role role) {
        if (username == null || username.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            return;
        }
        if (userRepository.findByUsername(username).isPresent()) {
            return;
        }
        userRepository.save(AppUser.create(username, passwordEncoder.encode(rawPassword), displayName, role));
        log.info("seeded {} account: {} (password from env)", role.label(), username);
    }
}
