package bikerental.config;

import bikerental.controller.AuthController;
import bikerental.model.Admin;
import com.cloudinary.Cloudinary;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("render")
public class CatalogCheck implements ApplicationRunner {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final AuthController auth;
    public CatalogCheck(JdbcTemplate db, TransactionTemplate tx, AuthController auth) {
        this.db=db; this.tx=tx; this.auth=auth;
    }

    long count(String query) { return db.queryForObject(query,Long.class); }
    public void run(ApplicationArguments args) {
        try {
            String url=System.getenv("CLOUDINARY_URL").trim().replaceFirst("^CLOUDINARY_URL=", "").trim()
                .replaceAll("^[\\x22']|[\\x22']$", "");
            System.out.println("CatalogCheck URL scheme="+url.startsWith("cloudinary://")+" has separator="+url.contains("@"));
            if(!url.startsWith("cloudinary://"))throw new IllegalArgumentException();
            System.out.println("CatalogCheck URL structure valid="+url.matches("cloudinary://[0-9]+:[A-Za-z0-9_-]+@[a-zA-Z0-9_-]+/?"));
            var result=new Cloudinary(url).api().ping(new java.util.HashMap<>());
            System.out.println("CatalogCheck Cloudinary ping="+ "ok".equals(result.get("status")));
        } catch(Exception e){ System.out.println("CatalogCheck Cloudinary "+e.getClass().getSimpleName()+" "+e.getStackTrace()[0].getClassName()); }
        try {
            var req=HttpRequest.newBuilder(URI.create("https://api.brevo.com/v3/senders"))
                .header("api-key",System.getenv("BREVO_API_KEY").trim().replaceFirst("(?i)^BREVO_API_KEY *= *","").replaceAll("^[\\x22']|[\\x22']$", "")).timeout(Duration.ofSeconds(10)).GET().build();
            var res=HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.ofString());
            boolean active=false;
            if(res.statusCode()==200){
                for(var item:new ObjectMapper().readTree(res.body()).path("senders")){
                    if(item.path("email").asString().equalsIgnoreCase(System.getenv("BREVO_SENDER_EMAIL").trim()))
                        active=item.path("active").asBoolean();
                }
            }
            System.out.println("CatalogCheck Brevo sender lookup="+res.statusCode()+" active="+active);
        }catch(Exception ignored){System.out.println("CatalogCheck sender unavailable");}

        try {
            System.out.println("CatalogCheck unlinked bookings="+count("SELECT COUNT(*) FROM booking WHERE user_id IS NULL"));
            System.out.println("CatalogCheck name phone matches="+count("SELECT COUNT(*) FROM booking b WHERE user_id IS NULL AND EXISTS (SELECT 1 FROM users u WHERE trim(u.phone)=trim(b.phone) AND trim(u.full_name)=trim(b.customer_name))"));
            System.out.println("CatalogCheck source counts="+db.queryForList("SELECT count(*) n, count(distinct l.source_user_id) owners, sum(l.source_user_id IS NULL) missing FROM booking b LEFT JOIN railway_legacy_links l ON l.booking_id=b.id WHERE b.user_id IS NULL"));
            System.out.println("CatalogCheck confirmed by linked history="+count("SELECT COUNT(*) FROM booking b JOIN railway_legacy_links l ON l.booking_id=b.id JOIN users u ON trim(b.phone)=trim(u.phone) AND trim(b.customer_name)=trim(u.full_name) WHERE b.user_id IS NULL AND EXISTS (SELECT 1 FROM booking prev JOIN railway_legacy_links p ON p.booking_id=prev.id WHERE prev.user_id=u.id AND p.source_user_id=l.source_user_id)"));
            System.out.println("CatalogCheck matching prior ID="+count("SELECT count(*) FROM booking b JOIN railway_legacy_links l ON b.id=l.booking_id JOIN users u ON u.id=l.source_user_id AND trim(b.phone)=trim(u.phone) AND trim(b.customer_name)=trim(u.full_name) WHERE b.user_id IS NULL"));
        }catch(Exception ignored){System.out.println("CatalogCheck lookup unavailable");}
    }
}
