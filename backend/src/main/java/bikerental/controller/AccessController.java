package bikerental.controller;

import bikerental.security.AdminGuard;
import bikerental.model.UserAccount;
import jakarta.persistence.*;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/access")
public class AccessController {
    @org.springframework.beans.factory.annotation.Autowired private bikerental.security.LoginHistory history;
    @GetMapping("/history")
    public java.util.List<bikerental.security.LoginHistory.Event> recent(@AuthenticationPrincipal Jwt jwt) {
        return history.recent(jwt.getSubject());
    }
    private final AdminGuard guard;
    @PersistenceContext private EntityManager em;
    public AccessController(AdminGuard guard){this.guard=guard;}
    public record Proof(String password,String code) {}
    @GetMapping("/admin/status")
    public Map<String,Object> status() {return guard.status();}
    @PostMapping("/admin/setup")
    public Map<String,String> setup(@RequestBody Proof proof){return guard.setup(proof.password());}
    @PostMapping("/admin/confirm")
    public void confirm(@RequestBody Proof proof){guard.confirm(proof.code());}
    @PostMapping("/revoke")
    @Transactional
    public void revoke(@AuthenticationPrincipal Jwt jwt) {
        if("admin".equals(jwt.getClaimAsString("scope"))) guard.revoke();
        else {
            UserAccount user=(UserAccount)em.createNativeQuery("SELECT * FROM users WHERE id = ?1 FOR UPDATE",UserAccount.class)
                .setParameter(1,Long.valueOf(jwt.getSubject())).getSingleResult();
            user.revokeSessions();
        }
    }
}
