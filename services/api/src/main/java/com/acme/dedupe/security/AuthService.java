package com.acme.dedupe.security;

import com.acme.dedupe.common.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public LoginResponse login(String username, String rawPassword) {
        AppUser user = userRepository.findByUsername(username)
                .orElseThrow(() -> ApiException.unauthorized("BAD_CREDENTIALS", "用户名或密码错误"));
        if (!user.isEnabled()) {
            throw ApiException.forbidden("USER_DISABLED", "该账号已被禁用");
        }
        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw ApiException.unauthorized("BAD_CREDENTIALS", "用户名或密码错误");
        }
        String token = jwtService.issue(user);
        return new LoginResponse(token, jwtService.ttlSeconds(), toDto(user));
    }

    public UserDto me(String username) {
        AppUser user = userRepository.findByUsername(username)
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHORIZED", "登录状态无效"));
        return toDto(user);
    }

    public static UserDto toDto(AppUser user) {
        return new UserDto(user.getId(), user.getUsername(), user.getDisplayName(), user.getRole().name(),
                user.getRole().label());
    }

    public record LoginRequest(@jakarta.validation.constraints.NotBlank(message = "用户名不能为空") String username,
                               @jakarta.validation.constraints.NotBlank(message = "密码不能为空") String password) {
    }

    public record UserDto(Long id, String username, String displayName, String role, String roleLabel) {
    }

    public record LoginResponse(String token, long expiresInSeconds, UserDto user) {
    }
}
