package bikerental.security;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="rental_admin_security")
public class AdminState {
    @Id Long id=1L;
    long generation;
    long lastStep=-1;
    String sealedSeed;
    String recoveryDigest;
    Instant setupUntil;
    boolean enabled;
    int failures;
    Instant lastFailure;
    public AdminState() {}
}
