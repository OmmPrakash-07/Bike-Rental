package bikerental.controller;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import bikerental.model.Bike;
import bikerental.model.CatalogPhoto;
import bikerental.repository.CatalogPhotoRepository;
import bikerental.service.BikeService;

@RestController
@RequestMapping("/api/bikes")
public class BikeController {

    private final BikeService service;

    private final CatalogPhotoRepository photos;

    @Value("${CLOUDINARY_URL:}")
    private String cloudinaryUrl;

    public BikeController(BikeService service, CatalogPhotoRepository photos) {
        this.service = service;
        this.photos = photos;
    }

    @GetMapping
    public List<Bike> getBikes() {
        return service.getAllBikes();
    }

    @GetMapping("/{id}")
    public Bike getBike(@PathVariable Long id) {
        return service.getBikeById(id);
    }

    @PostMapping
    public Bike addBike(@RequestBody Bike bike) {
        return service.addBike(bike);
    }

    @DeleteMapping("/{id}")
    public void deleteBike(@PathVariable Long id) {
        service.deleteBike(id);
    }

    @PutMapping("/{id}")
    public Bike updateBike(@PathVariable Long id, @RequestBody Bike bike) {
        return service.updateBike(id, bike);
    }

    @PostMapping("/upload")
    public String uploadImage(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image file is required");
        }
        if (file.getContentType() == null || !file.getContentType().startsWith("image/")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only image uploads are allowed");
        }
        if (file.getSize() > 5L * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image must be 5 MB or smaller");
        }

        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot read photo");
        }
        String type = RecoveredPhotoController.imageType(content);
        if (type == null || !List.of("image/jpeg", "image/png", "image/webp", "image/gif").contains(type)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use JPG, PNG, GIF or WebP");
        }
        String id = UUID.randomUUID().toString();
        if (!cloudinaryUrl.isBlank()) {
            try {
                String url = cloudinaryUrl.trim().replaceFirst("^CLOUDINARY_URL=", "").trim()
                    .replaceAll("^[\\x22']|[\\x22']$", "");
                if (!url.startsWith("cloudinary://")) throw new IllegalArgumentException();
                var result = new Cloudinary(url).uploader().upload(content,
                    ObjectUtils.asMap("resource_type", "image", "folder", "bike-rental",
                        "public_id", id, "overwrite", false));
                if (result.get("secure_url") instanceof String secure && secure.startsWith("https://")) {
                    return secure;
                }
            } catch (IOException | RuntimeException ex) {
                System.getLogger("BikeRental").log(System.Logger.Level.WARNING,
                    "Cloudinary unavailable. Saving vehicle image in the database.");
            }
        }
        photos.saveAndFlush(new CatalogPhoto(id, content));
        return "catalog/" + id;
    }

    @PutMapping("/{id}/available")
    public Bike makeAvailable(@PathVariable Long id) {
        return service.makeAvailable(id);
    }

    @PutMapping("/{id}/unavailable")
    public Bike makeUnavailable(@PathVariable Long id) {
        return service.makeUnavailable(id);
    }
}
