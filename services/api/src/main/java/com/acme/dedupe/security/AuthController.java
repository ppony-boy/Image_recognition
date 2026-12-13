package com.acme.dedupe.security;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public AuthService.LoginResponse login(@Valid @RequestBody AuthService.LoginRequest request) {
        return authService.login(request.username(), request.password());
    }

    @GetMapping("/me")
    public AuthService.UserDto me() {
        return authService.me(CurrentUser.username());
    }
}
