package bikerental.admin;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import jakarta.persistence.*;
import bikerental.model.Bike;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.security.Principal;

@RestController
@RequestMapping("/api/bookings/manage/dashboard")
public class DashboardController {
    @PersistenceContext private EntityManager em;
    private final AdminLedger ledger;
    public DashboardController(AdminLedger ledger) { this.ledger=ledger; }

    @GetMapping
    public Map<String,Object> dashboard(@RequestParam String month) {
        YearMonth end;
        try { end=YearMonth.parse(month); }
        catch(Exception e) { throw invalid(); }
        if(end.getYear()<2000 || end.isAfter(YearMonth.now(AdminLedger.IST))) throw invalid();
        var entries=em.createQuery("select a from AdminEntry a where a.day between :start and :end order by a.id desc",AdminEntry.class)
                .setParameter("start",end.minusMonths(5).atDay(1)).setParameter("end",end.atEndOfMonth()).getResultList();
        return Map.of("entries",entries,"blocked",ledger.accessList());
    }

    public record Access(Boolean blocked,String reason) {}
    public record Expense(String category,LocalDate day,Long vehicleId,BigDecimal cost,BigDecimal litres,String note) {}

    private ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Check date, vehicle, amount and note");
    }
    private String note(String text) {
        if(text==null || text.isBlank() || text.length()>180) throw invalid();
        return text.strip();
    }

    @PutMapping("/customers/{id}")
    public AdminEntry access(@PathVariable Long id,@RequestBody Access change,Principal actor) {
        if(change.blocked()==null) throw invalid();
        return ledger.access(id,change.blocked(),note(change.reason()),actor.getName());
    }

    @PostMapping("/expenses")
    @Transactional
    public AdminEntry record(@RequestBody Expense e,Principal actor) {
        if(e.category()==null || !Set.of("FUEL","MAINTENANCE","OTHER").contains(e.category()) ||
           e.day()==null || e.day().getYear()<2000 || e.day().isAfter(LocalDate.now(AdminLedger.IST)) ||
           e.cost()==null || e.cost().signum()<0 || e.cost().scale()>2 || e.cost().compareTo(BigDecimal.valueOf(100000000))>=0 ||
           (e.cost().signum()==0 && !"MAINTENANCE".equals(e.category()))) throw invalid();
        if("FUEL".equals(e.category())) {
            if(e.litres()==null || e.litres().signum()<=0 || e.litres().scale()>2 ||
               e.litres().compareTo(BigDecimal.valueOf(100000))>=0) throw invalid();
        } else if(e.litres()!=null) throw invalid();
        Bike bike=e.vehicleId()==null?null:em.find(Bike.class,e.vehicleId());
        if(bike==null && (e.vehicleId()!=null || !"OTHER".equals(e.category()))) throw invalid();
        var entry=new AdminEntry(e.category(),e.day(),e.vehicleId(),bike==null?null:bike.getName(),null,
                e.cost(),e.litres(),note(e.note()),actor.getName());
        em.persist(entry);
        return entry;
    }
}
