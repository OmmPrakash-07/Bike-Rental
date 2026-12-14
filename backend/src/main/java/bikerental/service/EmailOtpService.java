package bikerental.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import bikerental.model.UserAccount;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class EmailOtpService {

    private static final String BREVO_EMAIL_API =
            "https://api.brevo.com/v3/smtp/email";

    private final String apiKey;
    private final String senderEmail;
    private final String senderName;

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public EmailOtpService(
            @Value("${BREVO_API_KEY:}") String apiKey,
            @Value("${BREVO_SENDER_EMAIL:}") String senderEmail,
            @Value("${BREVO_SENDER_NAME:BikeRental}") String senderName,
            ObjectMapper objectMapper) {

        this.apiKey =
                bikerental.config.ProviderSettings.brevoKey(apiKey);

        this.senderEmail =
                bikerental.config.ProviderSettings.sender(senderEmail);

        this.senderName =
                senderName == null || senderName.isBlank()
                        ? "BikeRental"
                        : senderName.trim();

        this.objectMapper = objectMapper;

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public void sendVerificationOtp(
            UserAccount user,
            String otp,
            long expiryMinutes) {

        sendCode(user, otp, expiryMinutes, false);
    }

    public void sendResetOtp(UserAccount user, String otp, long minutes) {
        sendCode(user, otp, minutes, true);
    }

    private void sendCode(UserAccount user, String otp, long expiryMinutes, boolean reset) {
        validateConfiguration();

        if (user == null
                || user.getEmail() == null
                || user.getEmail().isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "User email is required");
        }

        String fullName =
                user.getFullName() == null
                        || user.getFullName().isBlank()
                        ? "Customer"
                        : user.getFullName().trim();

        String title = reset ? "Reset your password" : "Verify your email";
        String subject = reset ? "BikeRental password reset code" : "BikeRental email verification code";
        String note = reset ? "If you didn't request this reset, ignore this email. Your password hasn't changed."
                : "If you didn't create this account, ignore this email.";
        String textContent = title + ": " + otp + "\nExpires in " + expiryMinutes +
                " minutes. Never share your code.\n" + note;
        String html = """
            <div style="background:#eef2f7;padding:24px 12px;font:16px/1.5 Arial,sans-serif;color:#182234">
              <div style="max-width:480px;margin:auto;background:#fff;border-radius:18px;overflow:hidden">
                <div style="background:#111827;color:white;font-size:22px;font-weight:bold;padding:20px 24px">Bike<span style="color:#ff893a">Rental</span></div>
                <div style="padding:24px">
                  <h1 style="font-size:23px;margin:0">%s</h1>
                  <p>Enter this code on BikeRental within %d minutes.</p>
                  <div style="background:#fff3e8;text-align:center;font:bold 30px monospace;letter-spacing:5px;padding:16px;border-radius:12px">%s</div>
                  <p><b>Never share this code.</b> Our team will never ask for it.</p>
                  <p style="color:#536277;font-size:14px">%s</p>
                </div>
              </div>
            </div>
            """.formatted(title, expiryMinutes, otp, note);

        deliver(user,fullName,subject,html,textContent);
    }

    public void sendRide(UserAccount user, bikerental.model.Booking b, boolean reminder) {
        validateConfiguration();
        String subject = (reminder ? "Pickup reminder" : "Booking approved") + " · BikeRental #" + b.getId();
        String text = subject + "\n" + b.getBikeName() + "\nPickup (IST) " +
                b.getStartDateTime().format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", java.util.Locale.ENGLISH)) +
                "\nRental total INR " + String.format(java.util.Locale.ROOT,"%.2f",b.getTotalAmount()) +
                "\nCheck My Bookings before pickup. Confirm the location with the shop.";
        String html = "<div style='font:16px/1.7 Arial;color:#17243b'><h2>BikeRental</h2>" +
                org.springframework.web.util.HtmlUtils.htmlEscape(text).replace("\n","<br>") + "</div>";
        deliver(user,"Customer",subject,html,text);
    }

    private void deliver(UserAccount user,String fullName,String subject,String html,String textContent) {
        Map<String, Object> sender = Map.of(
                "name", senderName,
                "email", senderEmail
        );

        Map<String, Object> recipient = Map.of(
                "email", user.getEmail(),
                "name", fullName
        );

        Map<String, Object> payload = Map.of(
                "sender", sender,
                "to", List.of(recipient),
                "subject", subject,
                "htmlContent", html, "textContent", textContent
        );

        String requestBody;

        try {

            requestBody =
                    objectMapper.writeValueAsString(payload);

        } catch (JacksonException ex) {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Could not prepare verification email",
                    ex);
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BREVO_EMAIL_API))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("api-key", apiKey)
                .POST(
                        HttpRequest.BodyPublishers
                                .ofString(requestBody))
                .build();

        try {

            HttpResponse<String> response =
                    httpClient.send(
                            request,
                            HttpResponse.BodyHandlers.ofString());

            int status = response.statusCode();

            if (status < 200 || status >= 300) {

                System.err.println(
                        "Brevo email API returned HTTP "
                                + status);

                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Could not send email. "
                                + "Please try again");
            }

            System.out.println(
                    "Email sent successfully "
                            + "using Brevo API");

        } catch (InterruptedException ex) {

            Thread.currentThread().interrupt();

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Verification email request was interrupted",
                    ex);

        } catch (IOException ex) {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Could not connect to email service. "
                            + "Please try again",
                    ex);
        }
    }

    private void validateConfiguration() {

        if (apiKey.isBlank()
                || senderEmail.isBlank()
                || senderName.isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Email verification service is not configured");
        }
    }
}