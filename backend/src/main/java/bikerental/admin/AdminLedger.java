package bikerental.admin;

import bikerental.model.Bike;
import bikerental.model.UserAccount;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminLedger {
    static final ZoneId IST=ZoneId.of("Asia/Kolkata");
    @PersistenceContext private EntityManager em;

    private boolean restricted(Long id) {
        if(em.find(UserAccount.class,id,LockModeType.PESSIMISTIC_WRITE)==null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return em.createQuery("select a from AdminEntry a where a.customerId=:id order by a.id desc",AdminEntry.class)
            .setParameter("id",id).setLockMode(LockModeType.PESSIMISTIC_WRITE).setMaxResults(1)
            .getResultList().stream().anyMatch(a->"BLOCK".equals(a.getCategory()));
    }

    public void checkRider(Long id) {
        if(restricted(id)) throw new ResponseStatusException(HttpStatus.CONFLICT,"Booking access paused. Contact the shop.");
    }

    @Transactional
    public AdminEntry access(Long id,boolean block,String reason,String actor) {
        if(restricted(id)==block) throw new ResponseStatusException(HttpStatus.CONFLICT,"Refresh customer access");
        var entry=new AdminEntry(block?"BLOCK":"RESTORE",null,null,null,id,null,null,reason,actor);
        em.persist(entry);
        return entry;
    }

    public void maintenance(Bike bike,boolean enabled) {
        em.persist(new AdminEntry(enabled?"SERVICE_START":"SERVICE_END",null,bike.getId(),bike.getName(),null,null,null,
                enabled?"Maintenance started":"Maintenance finished","admin"));
    }

    @Transactional
    public void audit(String action,String actor) {
        em.persist(new AdminEntry("ACTION",null,null,null,null,null,null,action,actor));
    }

    public List<AdminEntry> accessList() {
        return em.createQuery("select a from AdminEntry a where a.id in (select max(b.id) from AdminEntry b where b.customerId is not null group by b.customerId) and a.category='BLOCK'",AdminEntry.class).getResultList();
    }
}
