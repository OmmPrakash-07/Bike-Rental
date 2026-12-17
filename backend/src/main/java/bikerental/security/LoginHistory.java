package bikerental.security;

import java.time.Instant;
import java.util.List;
import jakarta.persistence.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

@Service
public class LoginHistory {
    @PersistenceContext private EntityManager em;
    public record Event(Instant at,boolean success) {}

    @Transactional
    public void record(String key,boolean success){
        em.persist(new LoginEvent(key,success));
    }
    public List<Event> recent(String key){
        return em.createQuery("from LoginEvent e where e.principalKey=:key order by e.id desc",LoginEvent.class)
            .setParameter("key",key).setMaxResults(20).getResultList().stream()
            .map(e->new Event(e.recordedAt,e.successful)).toList();
    }
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=86400000,initialDelay=3600000)
    @Transactional
    public void trim(){
        em.createQuery("delete from LoginEvent e where e.recordedAt<:cut")
          .setParameter("cut",Instant.now().minusSeconds(30L*86400)).executeUpdate();
    }
}
