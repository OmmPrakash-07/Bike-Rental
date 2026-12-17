package bikerental.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import bikerental.dto.AuthResponse;
import bikerental.security.AdminGuard;
import bikerental.security.JwtTokenService;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Value("${app.admin.username:}")
    private String adminUsername;

    @Value("${app.admin.password:}")
    private String adminPassword;

    private final AuthLimits limits = new AuthLimits();
    private final JwtTokenService tokenService;

    public record Credentials(String username,String password,String code) {}
    private final AdminGuard guard;
    public AuthController(JwtTokenService tokenService,AdminGuard guard) {
        this.guard=guard;
        this.tokenService = tokenService;
    }

    @PostMapping("/login")
    public AuthResponse login(@RequestBody(required = false) Credentials admin) {
        if (isBlank(adminUsername) || isBlank(adminPassword)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Admin login is not configured");
        }

        if (admin == null || isBlank(admin.username()) || admin.password() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Username and password are required");
        }

        limits.check("admin", admin.username(), 12);
        boolean usernameMatches = secureEquals(adminUsername, admin.username());
        boolean passwordMatches = secureEquals(adminPassword, admin.password());

        long generation=usernameMatches ? guard.login(passwordMatches,admin.code()) : -1;
        if (generation<0) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }

        return tokenService.createAdminToken(generation);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean secureEquals(String expected, String actual) {
        if (actual == null) return false;
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }
}

