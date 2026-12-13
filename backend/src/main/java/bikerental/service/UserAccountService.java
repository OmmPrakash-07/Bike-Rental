package bikerental.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import bikerental.dto.AdminUserSummary;
import bikerental.dto.EmailOtpResendRequest;
import bikerental.dto.EmailOtpVerifyRequest;
import bikerental.dto.OtpChallengeResponse;
import bikerental.dto.UserLoginRequest;
import bikerental.dto.UserProfile;
import bikerental.dto.UserSignupRequest;
import bikerental.model.UserAccount;
import bikerental.repository.BookingRepository;
import bikerental.repository.UserAccountRepository;

@Service
public class UserAccountService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OTP_PATTERN = Pattern.compile("^[0-9]{6}$");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserAccountRepository repository;
    private final BookingRepository bookingRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailOtpService emailOtpService;
    private final long otpExpiryMinutes;
    private final long otpResendSeconds;
    private final int otpMaxAttempts;

    public UserAccountService(
            UserAccountRepository repository,
            BookingRepository bookingRepository,
            PasswordEncoder passwordEncoder,
            EmailOtpService emailOtpService,
            @Value("${app.otp.email.expiry-minutes:5}") long otpExpiryMinutes,
            @Value("${app.otp.email.resend-seconds:60}") long otpResendSeconds,
            @Value("${app.otp.email.max-attempts:5}") int otpMaxAttempts) {
        this.repository = repository;
        this.bookingRepository = bookingRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailOtpService = emailOtpService;
        this.otpExpiryMinutes = Math.max(1, otpExpiryMinutes);
        this.otpResendSeconds = Math.max(30, otpResendSeconds);
        this.otpMaxAttempts = Math.max(3, otpMaxAttempts);
    }

    @Transactional
    public OtpChallengeResponse signup(UserSignupRequest request) {
        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Signup data is required");
        }

        String fullName = normalizeName(request.fullName());
        String email = normalizeEmail(request.email());
        String phone = normalizePhone(request.phone());
        validatePassword(request.password());

        UserAccount emailOwner =
                repository.findByEmailIgnoreCase(email)
                        .orElse(null);

        UserAccount phoneOwner =
                repository.findByPhone(phone)
                        .orElse(null);

        /*
         * A verified account owns its email permanently.
         */
        if (emailOwner != null
                && emailOwner.isEmailVerified()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "An account with this email already exists");
        }

        /*
         * Normal case:
         *
         * The requested email already belongs to the same
         * pending account as the phone number.
         */
        if (emailOwner != null
                && phoneOwner != null
                && emailOwner.getId().equals(
                        phoneOwner.getId())) {

            enforceResendCooldown(
                    emailOwner);

            updatePendingSignup(
                    emailOwner,
                    fullName,
                    email,
                    phone,
                    request.password());

            return issueEmailOtp(
                    emailOwner,
                    false);
        }

        /*
         * EMAIL-CORRECTION RECOVERY
         * -------------------------
         *
         * Example:
         *
         * 1. Customer signs up with:
         *      wrong@email.com + 9876543210
         *
         * 2. OTP is sent, but the customer notices that the
         *    email was typed incorrectly.
         *
         * 3. Customer signs up again with:
         *      correct@email.com + 9876543210
         *
         * The phone is already attached to the first pending
         * account. Previously this produced HTTP 409 forever.
         *
         * We now allow the SAME pending customer to correct
         * the email only when:
         *
         * - the phone-owned account is still UNVERIFIED;
         * - the requested new email is not owned by another
         *   account; and
         * - the supplied password matches the password used
         *   for the pending account.
         *
         * The password check prevents somebody who merely
         * knows another person's phone number from stealing
         * that pending signup.
         *
         * The same database row is reused, so the wrong email
         * does not remain as a duplicate customer record.
         */
        if (phoneOwner != null
                && !phoneOwner.isEmailVerified()
                && emailOwner == null) {

            if (!passwordEncoder.matches(
                    request.password(),
                    phoneOwner.getPasswordHash())) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "This phone number is linked to a pending signup. Use the same password to correct the email");
            }

            /*
             * Email correction is allowed immediately.
             * The old OTP becomes invalid as soon as the new
             * OTP/hash below replaces it.
             */
            updatePendingSignup(
                    phoneOwner,
                    fullName,
                    email,
                    phone,
                    request.password());

            return issueEmailOtp(
                    phoneOwner,
                    false);
        }

        /*
         * If the new email is already attached to a different
         * unverified signup, do not merge two accounts.
         */
        if (emailOwner != null
                && phoneOwner != null
                && !emailOwner.getId().equals(
                        phoneOwner.getId())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This email and phone number belong to different pending signups");
        }

        /*
         * A verified phone owner cannot be replaced by a new
         * signup.
         */
        if (phoneOwner != null
                && phoneOwner.isEmailVerified()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "An account with this phone number already exists");
        }

        /*
         * Existing pending email with a changed/free phone.
         * Keep the same account and OTP resend cooldown.
         */
        if (emailOwner != null) {

            enforceResendCooldown(
                    emailOwner);

            updatePendingSignup(
                    emailOwner,
                    fullName,
                    email,
                    phone,
                    request.password());

            return issueEmailOtp(
                    emailOwner,
                    false);
        }

        /*
         * Brand-new signup.
         */
        UserAccount user =
                new UserAccount();

        user.setCreatedAt(
                LocalDateTime.now());

        updatePendingSignup(
                user,
                fullName,
                email,
                phone,
                request.password());

        return issueEmailOtp(
                user,
                false);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public UserAccount verifyEmail(EmailOtpVerifyRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email and verification code are required");
        }

        String email = normalizeEmail(request.email());
        String otp = request.otp() == null ? "" : request.otp().trim();
        if (!OTP_PATTERN.matcher(otp).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the 6-digit verification code");
        }

        UserAccount user = repository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired verification code"));

        if (user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already verified. Please login");
        }
        if (user.getEmailOtpHash() == null || user.getEmailOtpExpiresAt() == null
                || LocalDateTime.now().isAfter(user.getEmailOtpExpiresAt())) {
            clearOtp(user);
            repository.save(user);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Verification code expired. Request a new code");
        }
        if (user.getEmailOtpAttempts() >= otpMaxAttempts) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many incorrect attempts. Request a new code");
        }

        if (!passwordEncoder.matches(otp, user.getEmailOtpHash())) {
            user.setEmailOtpAttempts(user.getEmailOtpAttempts() + 1);
            repository.save(user);
            if (user.getEmailOtpAttempts() >= otpMaxAttempts) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many incorrect attempts. Request a new code");
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid verification code");
        }

        user.setEmailVerified(true);
        clearOtp(user);
        return repository.save(user);
    }

    @Transactional
    public OtpChallengeResponse resendEmailOtp(EmailOtpResendRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required");
        }
        String email = normalizeEmail(request.email());
        UserAccount user = repository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pending account not found"));

        if (user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already verified. Please login");
        }
        enforceResendCooldown(user);
        return issueEmailOtp(user, false);
    }

    public UserAccount authenticate(UserLoginRequest request) {
        if (request == null || request.email() == null || request.password() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email and password are required");
        }

        String email = normalizeEmail(request.email());
        UserAccount user = repository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));

        if (!user.isActive() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        if (!user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Email verification required");
        }
        return user;
    }

    public UserAccount getRequiredUser(Long userId) {
        if (userId == null || userId <= 0) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid user token");
        }
        UserAccount user = repository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User account not found"));
        if (!user.isActive()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "User account is disabled");
        }
        if (!user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Email verification required");
        }
        return user;
    }

    @Transactional(readOnly = true)
    public List<AdminUserSummary> listUsersForAdmin() {
        return repository.findAllByOrderByCreatedAtDesc()
                .stream()
                .map(user -> new AdminUserSummary(
                        user.getId(),
                        user.getFullName(),
                        user.getEmail(),
                        user.getPhone(),
                        user.isEmailVerified(),
                        user.isActive(),
                        user.getCreatedAt(),
                        bookingRepository.countByUserId(user.getId())))
                .toList();
    }

    public UserProfile toProfile(UserAccount user) {
        return new UserProfile(user.getId(), user.getFullName(), user.getEmail(), user.getPhone());
    }

    private void updatePendingSignup(
            UserAccount user,
            String fullName,
            String email,
            String phone,
            String rawPassword) {

        user.setFullName(
                fullName);

        user.setEmail(
                email);

        user.setPhone(
                phone);

        user.setPasswordHash(
                passwordEncoder.encode(
                        rawPassword));

        user.setActive(
                true);

        user.setEmailVerified(
                false);

        /*
         * Any OTP that was sent to an older/wrong email
         * must stop being valid before a replacement OTP is
         * issued.
         */
        clearOtp(
                user);

        repository.save(
                user);
    }

    private OtpChallengeResponse issueEmailOtp(UserAccount user, boolean enforceCooldown) {
        if (enforceCooldown) {
            enforceResendCooldown(user);
        }

        String otp = String.format(Locale.ROOT, "%06d", SECURE_RANDOM.nextInt(1_000_000));
        LocalDateTime now = LocalDateTime.now();
        user.setEmailOtpHash(passwordEncoder.encode(otp));
        user.setEmailOtpExpiresAt(now.plusMinutes(otpExpiryMinutes));
        user.setEmailOtpAttempts(0);
        user.setEmailOtpLastSentAt(now);
        repository.save(user);

        emailOtpService.sendVerificationOtp(user, otp, otpExpiryMinutes);

        return new OtpChallengeResponse(
                "Verification code sent to your email",
                user.getEmail(),
                otpExpiryMinutes * 60,
                otpResendSeconds);
    }

    private void enforceResendCooldown(UserAccount user) {
        LocalDateTime lastSent = user.getEmailOtpLastSentAt();
        if (lastSent == null) {
            return;
        }
        long elapsed = Duration.between(lastSent, LocalDateTime.now()).getSeconds();
        long remaining = otpResendSeconds - elapsed;
        if (remaining > 0) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Please wait " + remaining + " seconds before requesting another code");
        }
    }

    private void clearOtp(UserAccount user) {
        user.setEmailOtpHash(null);
        user.setEmailOtpExpiresAt(null);
        user.setEmailOtpAttempts(0);
        user.setEmailOtpLastSentAt(null);
    }

    private String normalizeName(String value) {
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Full name is required");
        }
        String name = value.trim().replaceAll("\\s+", " ");
        if (name.length() < 2 || name.length() > 80) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Full name must be between 2 and 80 characters");
        }
        return name;
    }

    private String normalizeEmail(String value) {
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required");
        }
        String email = value.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 160 || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid email address");
        }
        return email;
    }

    private String normalizePhone(String value) {
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phone number is required");
        }
        String phone = value.replaceAll("\\D", "");
        if (!phone.matches("^[0-9]{10}$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid 10-digit phone number");
        }
        return phone;
    }

    private void validatePassword(String password) {
        if (password == null || password.length() < 8 || password.length() > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be between 8 and 72 characters");
        }
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        if (!hasLetter || !hasDigit) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must include at least one letter and one number");
        }
    }

    // Signup codes are cleared at verification. Only verified accounts can use this flow.
    @Transactional
    public void requestReset(String email) {
        UserAccount user = repository.findLockedByEmailIgnoreCase(normalizeEmail(email)).orElse(null);
        if (user == null || !user.isActive() || !user.isEmailVerified()) return;
        LocalDateTime now = LocalDateTime.now();
        if (user.getEmailOtpLastSentAt() != null &&
                now.isBefore(user.getEmailOtpLastSentAt().plusSeconds(otpResendSeconds))) return;
        String code = String.format(Locale.ROOT, "%06d", SECURE_RANDOM.nextInt(1_000_000));
        user.setEmailOtpHash(passwordEncoder.encode("reset:" + code));
        user.setEmailOtpExpiresAt(now.plusMinutes(otpExpiryMinutes));
        user.setEmailOtpAttempts(0);
        user.setEmailOtpLastSentAt(now);
        emailOtpService.sendResetOtp(user, code, otpExpiryMinutes);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void resetPassword(String email, String otp, String password) {
        validatePassword(password);
        if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password exceeds 72 bytes");
        var invalid = new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired reset code");
        if (otp == null || !OTP_PATTERN.matcher(otp).matches()) throw invalid;
        UserAccount user = repository.findLockedByEmailIgnoreCase(normalizeEmail(email)).orElseThrow(() -> invalid);
        if (!user.isActive() || !user.isEmailVerified() || user.getEmailOtpHash() == null
                || user.getEmailOtpExpiresAt() == null || !LocalDateTime.now().isBefore(user.getEmailOtpExpiresAt())
                || user.getEmailOtpAttempts() >= otpMaxAttempts) throw invalid;
        if (!passwordEncoder.matches("reset:" + otp, user.getEmailOtpHash())) {
            user.setEmailOtpAttempts(user.getEmailOtpAttempts() + 1);
            throw invalid;
        }
        user.setPasswordHash(passwordEncoder.encode(password));
        user.revokeSessions();
        clearOtp(user);
    }
}
