package bikerental.controller;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
public class RecoveredPhotoController {
    private final JdbcTemplate jdbc;

    public RecoveredPhotoController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public static String imageType(byte[] data) {
        if (data == null || data.length < 16) return null;
        String header = new String(data, 0, 16, StandardCharsets.ISO_8859_1);
        if (header.startsWith("\377\330\377")) return "image/jpeg";
        if (header.startsWith("\211PNG\r\n\032\n")) return "image/png";
        if (header.startsWith("RIFF") && header.startsWith("WEBP", 8)) return "image/webp";
        if (header.startsWith("GIF87a") || header.startsWith("GIF89a")) return "image/gif";
        if (header.startsWith("ftypavif", 4) || header.startsWith("ftypavis", 4)) return "image/avif";
        return null;
    }

    @GetMapping("/api/bikes/{id}/photo")
    public ResponseEntity<byte[]> photo(@PathVariable("id") long id) {
        var photos = jdbc.query("""
            SELECT a.photo FROM railway_photo_archive a JOIN bike b ON b.id=a.bike_id
            WHERE b.id=? AND b.image_url=?
            """, (rs, index) -> rs.getBytes(1), id, "/api/bikes/" + id + "/photo");
        if (photos.isEmpty()) return ResponseEntity.notFound().build();
        byte[] photo = photos.get(0);
        String type = imageType(photo);
        if (type == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(type))
            .header("X-Content-Type-Options", "nosniff")
            .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic()).body(photo);
    }
}
