package bikerental.admin;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import lombok.Getter;

@Entity
@Getter
@Table(name="rental_admin_entries", indexes={
    @Index(columnList="customer_id,id"), @Index(columnList="entry_day")})
public class AdminEntry {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(name="entry_day",nullable=false) private LocalDate day;
    private LocalDateTime loggedAt;
    private String category;
    private Long vehicleId;
    private String vehicle;
    @Column(name="customer_id") private Long customerId;
    @Column(precision=14,scale=2) private BigDecimal cost;
    @Column(precision=9,scale=2) private BigDecimal litres;
    private String note;
    private String actor;

    protected AdminEntry() {}
    AdminEntry(String category,LocalDate day,Long vehicleId,String vehicle,Long customerId,
               BigDecimal cost,BigDecimal litres,String note,String actor) {
        this.category=category;
        this.loggedAt=LocalDateTime.now(AdminLedger.IST);
        this.day=day==null?loggedAt.toLocalDate():day;
        this.vehicleId=vehicleId;
        this.vehicle=vehicle;
        this.customerId=customerId;
        this.cost=cost;
        this.litres=litres;
        this.note=note;
        this.actor=actor;
    }
}
