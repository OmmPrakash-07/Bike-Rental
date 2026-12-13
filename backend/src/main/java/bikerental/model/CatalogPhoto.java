package bikerental.model;

import jakarta.persistence.*;
import lombok.Getter;

@Entity
@Getter
public class CatalogPhoto {
    @Id @Column(length=36)
    private String id;
    @Lob @Column(nullable=false, columnDefinition="MEDIUMBLOB")
    private byte[] content;

    protected CatalogPhoto() {}
    public CatalogPhoto(String id, byte[] content) {
        this.id = id;
        this.content = content;
    }
}
