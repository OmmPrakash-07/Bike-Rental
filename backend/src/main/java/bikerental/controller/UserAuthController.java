package bikerental.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import bikerental.dto.AuthResponse;
import bikerental.dto.EmailOtpResendRequest;
import bikerental.dto.EmailOtpVerifyRequest;
import bikerental.dto.OtpChallengeResponse;
import bikerental.dto.UserLoginRequest;
import bikerental.dto.UserSignupRequest;
import bikerental.model.UserAccount;
import bikerental.security.JwtTokenService;
import bikerental.service.UserAccountService;

@RestController
@RequestMapping("/api/user-auth")
public class UserAuthController {

    @org.springframework.beans.factory.annotation.Autowired private bikerental.security.LoginHistory history;
    @org.springframework.beans.factory.annotation.Autowired private bikerental.repository.UserAccountRepository accounts;
    private final UserAccountService userService;
    private final AuthLimits limits = new AuthLimits();
    private final JwtTokenService tokenService;

    public UserAuthController(UserAccountService userService, JwtTokenService tokenService) {
        this.userService = userService;
        this.tokenService = tokenService;
    }

    @PostMapping("/signup")
    public OtpChallengeResponse signup(@RequestBody(required = false) UserSignupRequest request) {
        limits.check("send", request == null ? null : request.email(), 4);
        return userService.signup(request);
    }

    @PostMapping("/verify-email")
    public AuthResponse verifyEmail(@RequestBody(required = false) EmailOtpVerifyRequest request) {
        limits.check("verify", request == null ? null : request.email(), 8);
        UserAccount user = userService.verifyEmail(request);
        return tokenService.createUserToken(user);
    }

    @PostMapping("/resend-email-otp")
    public OtpChallengeResponse resendEmailOtp(@RequestBody(required = false) EmailOtpResendRequest request) {
        limits.check("send", request == null ? null : request.email(), 4);
        return userService.resendEmailOtp(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@RequestBody(required = false) UserLoginRequest request) {
        limits.check("login", request == null ? null : request.email(), 10);
        UserAccount user;
        try { user=userService.authenticate(request); }
        catch(org.springframework.web.server.ResponseStatusException failure) {
            if(failure.getStatusCode().value()==401)
                accounts.findByEmailIgnoreCase(request.email().strip()).ifPresent(u->history.record(u.getId().toString(),false));
            throw failure;
        }
        history.record(user.getId().toString(),true);
        return tokenService.createUserToken(user);
    }

    public record ResetRequest(String email, String otp, String password) {}

    @PostMapping("/forgot-password")
    public java.util.Map<String, Boolean> forgot(@RequestBody ResetRequest request) {
        limits.check("reset-send", request == null ? null : request.email(), 4);
        userService.requestReset(request.email());
        return java.util.Map.of("ok", true);
    }

    @PostMapping("/reset-password")
    public java.util.Map<String, Boolean> reset(@RequestBody ResetRequest request) {
        limits.check("reset-verify", request == null ? null : request.email(), 8);
        userService.resetPassword(request.email(), request.otp(), request.password());
        return java.util.Map.of("ok", true);
    }
}
