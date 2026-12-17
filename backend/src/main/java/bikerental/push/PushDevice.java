package bikerental.push;

import jakarta.persistence.*;

@Entity
@Table(name="rental_push_devices",indexes=@Index(columnList="owner_id"))
public class PushDevice {
    @Id @Column(length=64) String fingerprint;
    @Column(name="owner_id",nullable=false) long owner;
    long sessionVersion;
    @Column(length=2048,nullable=false) String endpoint;
    String snapshot;
    @Version Long revision;
    protected PushDevice(){}
}
