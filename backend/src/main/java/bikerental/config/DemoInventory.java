package bikerental.config;

import bikerental.model.Bike;
import bikerental.repository.BikeRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "demo.inventory", havingValue = "true")
public class DemoInventory implements ApplicationRunner {
    private final BikeRepository bikes;

    public DemoInventory(BikeRepository bikes) {
        this.bikes = bikes;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (bikes.count() != 0) return;
        add(1, "Royal Enfield Classic 350", "Bike", "PETROL", 1200, 150);
        add(2, "KTM Duke 200", "Bike", "PETROL", 1100, 140);
        add(3, "Bajaj Pulsar 150", "Bike", "PETROL", 700, 90);
        add(4, "Yamaha MT-15", "Bike", "PETROL", 1000, 125);
        add(5, "TVS Apache RTR 160", "Bike", "PETROL", 850, 110);
        add(6, "Honda Activa 6G", "Scooty", "PETROL", 450, 60);
        add(7, "TVS Jupiter", "Scooty", "PETROL", 450, 60);
        add(8, "Suzuki Access 125", "Scooty", "PETROL", 500, 65);
        add(9, "Ather 450X", "Scooty", "ELECTRIC", 650, 85);
        add(10, "TVS iQube", "Scooty", "ELECTRIC", 600, 80);
        bikes.flush();
        System.out.println("Inserted 10 unavailable demo vehicles");
    }

    private void add(int number, String model, String type, String fuel, int daily, double hourly) {
        Bike bike = new Bike();
        bike.setName("Demo - " + model);
        bike.setType(type);
        bike.setFuelType(fuel);
        bike.setModelYear(2024);
        bike.setPricePerDay(daily);
        bike.setPricePerHour(hourly);
        bike.setAvailable(false);
        bike.setImageUrl("https://bike-rental-phi.vercel.app/demo/ride-" + number + ".svg");
        bikes.save(bike);
    }
}
