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
            var admin = new Admin();
            admin.setUsername(System.getenv("ADMIN_USERNAME"));
            admin.setPassword(System.getenv("ADMIN_PASSWORD"));
            boolean ok=!auth.login(admin).token().isBlank();
            System.out.println("CatalogCheck admin token issued="+ok);
        } catch(Exception ignored) { System.out.println("CatalogCheck admin failed"); }
        try {
            String url=System.getenv("CLOUDINARY_URL").trim().replaceFirst("^CLOUDINARY_URL=", "").trim()
                .replaceAll("^[\\x22']|[\\x22']$", "");
            if(!url.startsWith("cloudinary://"))throw new IllegalArgumentException();
            var result=new Cloudinary(url).api().ping(new java.util.HashMap<>());
            System.out.println("CatalogCheck Cloudinary ping="+ "ok".equals(result.get("status")));
        } catch(Exception e){ System.out.println("CatalogCheck Cloudinary "+e.getClass().getSimpleName()); }
        try {
            var req=HttpRequest.newBuilder(URI.create("https://api.brevo.com/v3/senders"))
                .header("api-key",System.getenv("BREVO_API_KEY").trim()).timeout(Duration.ofSeconds(10)).GET().build();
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
            db.execute("CREATE TABLE IF NOT EXISTS rental_migration_history (task VARCHAR(64) PRIMARY KEY, done_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            tx.executeWithoutResult(status->{
                if(count("SELECT COUNT(*) FROM rental_migration_history WHERE task='original-status-20261213'")>0)return;
                String joined=" FROM bike b JOIN railway_photo_archive a ON a.bike_id=b.id";
                if(count("SELECT COUNT(*)"+joined)!=20)throw new IllegalStateException();
                db.update("INSERT INTO rental_migration_history (task) VALUES ('original-status-20261213')");
                db.update("UPDATE bike b JOIN railway_photo_archive a ON a.bike_id=b.id SET b.available=a.original_available WHERE b.available<>a.original_available");
                if(count("SELECT COUNT(*)"+joined+" WHERE b.available=a.original_available")!=20)throw new IllegalStateException();
            });
            System.out.println("CatalogCheck restored available="+count("SELECT COUNT(*) FROM bike b JOIN railway_photo_archive a ON a.bike_id=b.id WHERE b.available=1"));
        }catch(Exception e){ System.out.println("CatalogCheck status failed "+e.getClass().getSimpleName()); }
    }
}
