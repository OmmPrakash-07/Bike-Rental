package bikerental.controller;

import bikerental.repository.CatalogPhotoRepository;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.util.UUID;
import java.time.Duration;

@RestController
public class CatalogPhotoController {
    private final CatalogPhotoRepository photos;
    public CatalogPhotoController(CatalogPhotoRepository photos) { this.photos = photos; }

    @GetMapping("/uploads/catalog/{id}")
    public ResponseEntity<byte[]> get(@PathVariable("id") UUID id) {
        var image = photos.findById(id.toString());
        if (image.isEmpty()) return ResponseEntity.notFound().build();
        byte[] bytes = image.get().getContent();
        String type = RecoveredPhotoController.imageType(bytes);
        if (type == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(type))
            .header("X-Content-Type-Options","nosniff")
            .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic()).body(bytes);
    }
}
