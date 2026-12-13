package bikerental.repository;

import bikerental.model.CatalogPhoto;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CatalogPhotoRepository extends JpaRepository<CatalogPhoto,String> {}
