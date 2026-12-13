package bikerental.config;

import com.cloudinary.Cloudinary;
import java.util.Map;
import java.util.regex.Pattern;

public final class ProviderSettings {
    private ProviderSettings() {}

    private static String clean(String key, String raw) {
        if (raw == null) return "";
        return raw.strip().replaceFirst("(?i)^(?:export\\s+)?" + key + "\\s*=\\s*", "")
                .replaceAll("^[\"'<>\\s]+|[\"'<>\\s]+$", "");
    }

    public static String brevoKey(String raw) {
        return clean("BREVO_API_KEY", raw).replaceFirst("(?i)^(?:Bearer|api-key:)\\s+", "").strip();
    }

    public static String sender(String raw) {
        return clean("BREVO_SENDER_EMAIL", raw);
    }

    public static Cloudinary cloud(String raw) {
        String value = clean("CLOUDINARY_URL", raw).replaceAll("[<>\\s]", "");
        var parts = Pattern.compile("^cloudinary://([0-9]+):([A-Za-z0-9_-]+)@([A-Za-z0-9_-]+)/?$")
                .matcher(value);
        if (!parts.matches()) throw new IllegalArgumentException("Invalid Cloudinary credentials format");
        return new Cloudinary(Map.of("api_key", parts.group(1), "api_secret", parts.group(2),
                "cloud_name", parts.group(3), "secure", true));
    }
}
