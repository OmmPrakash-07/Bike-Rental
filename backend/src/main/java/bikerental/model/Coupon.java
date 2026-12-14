package bikerental.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.LocalDate;

@Entity
public class Coupon {
    @Id public String code;
    public Integer percentOff;
    public LocalDate expiresOn;
    public boolean enabled;

    public boolean valid(LocalDate today) {
        return enabled && expiresOn != null && !expiresOn.isBefore(today)
            && percentOff != null && percentOff > 0 && percentOff < 100;
    }
}
