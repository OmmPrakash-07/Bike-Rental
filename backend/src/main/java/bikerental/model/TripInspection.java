package bikerental.model;
import jakarta.persistence.*;

@Entity
@Table(uniqueConstraints=@UniqueConstraint(columnNames={"booking_id","stage"}))
public class TripInspection {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="booking_id")
    @org.hibernate.annotations.OnDelete(action=org.hibernate.annotations.OnDeleteAction.CASCADE)
    public Booking booking;
    public String stage;
    public String notes;
    public boolean keysChecked,fuelChecked,conditionChecked;
    @Lob public byte[] photo;
}
