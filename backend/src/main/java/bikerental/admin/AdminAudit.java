package bikerental.admin;

import jakarta.servlet.http.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
public class AdminAudit implements WebMvcConfigurer {
    private final AdminLedger ledger;
    public AdminAudit(AdminLedger ledger) { this.ledger=ledger; }

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override public void afterCompletion(HttpServletRequest req,HttpServletResponse res,Object handler,Exception ex) {
                if(ex!=null || res.getStatus()/100!=2 || !java.util.Set.of("POST","PUT","DELETE","PATCH").contains(req.getMethod())) return;
                var auth=SecurityContextHolder.getContext().getAuthentication();
                if(auth==null || auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("SCOPE_admin"))) return;
                // Do not record bodies, query strings, tokens or credentials.
                String path=req.getRequestURI().split(";")[0];
                String action=req.getMethod()+" "+path;
                ledger.audit(action.substring(0,Math.min(230,action.length())),auth.getName());
            }
        }).addPathPatterns("/api/**").excludePathPatterns("/api/bookings/manage/dashboard/**","/api/bookings/manage/maintenance/**");
    }
}
