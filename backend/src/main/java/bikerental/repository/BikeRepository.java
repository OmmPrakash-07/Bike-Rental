package bikerental.repository;

import java.util.List;
import java.util.Optional;


import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;

import bikerental.model.Bike;

public interface BikeRepository extends JpaRepository<Bike, Long> {
    List<Bike> findByNameIgnoreCase(String name);

    @org.springframework.data.jpa.repository.Query(value = "SELECT * FROM bike WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<Bike> findByIdForUpdate(@Param("id") Long id);

    interface FleetRow {
        Long getId();
        String getName();
    }

    @org.springframework.data.jpa.repository.Query("select b.id as id,b.name as name from Bike b where b.available=true and (b.maintenance=false or b.maintenance is null)")
    List<FleetRow> operationalFleet();

}
