package bikerental.config;
import bikerental.model.UserAccount;
import bikerental.service.EmailOtpService;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.security.SecureRandom;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("render")
public record DeliveryProbe(JdbcTemplate db, EmailOtpService mail) {
    @EventListener(ApplicationReadyEvent.class)
    public void start(){
        Thread worker=new Thread(this::send,"delivery-check");
        worker.setDaemon(true);
        worker.start();
    }
    private void send(){
        String address=System.getenv("OTP_PROBE_RECIPIENT");
        if(address==null||address.isBlank())return;
        try{
            String marker="otp-probe-20261214";
            if(db.queryForObject("SELECT COUNT(*) FROM rental_migration_history WHERE task=?",Long.class,marker)>0)return;
            db.update("INSERT INTO rental_migration_history(task) VALUES (?)",marker);
            UserAccount u=new UserAccount();
            u.setEmail(address);
            u.setFullName("BikeRental delivery test (no action required)");
            String id=mail.sendTracked(u,Integer.toString(100000+new SecureRandom().nextInt(900000)),5);
            System.out.println("DeliveryProbe accepted");
            if(id==null||id.isBlank())return;
            var client=HttpClient.newHttpClient();
            var req=HttpRequest.newBuilder(URI.create("https://api.brevo.com/v3/smtp/statistics/events?messageId="+URLEncoder.encode(id,StandardCharsets.UTF_8)))
                .header("api-key",ProviderSettings.brevoKey(System.getenv("BREVO_API_KEY"))).timeout(Duration.ofSeconds(10)).GET().build();
            for(int delay:new int[]{5,15,30}){
                Thread.sleep(delay*1000L);
                var r=client.send(req,HttpResponse.BodyHandlers.ofString());
                if(r.statusCode()!=200){System.out.println("DeliveryProbe report status="+r.statusCode());return;}
                for(var event:new ObjectMapper().readTree(r.body()).path("events")){
                    if(!id.equals(event.path("messageId").asString()))continue;
                    String state=event.path("event").asString();
                    if(java.util.Set.of("delivered","blocked","hardBounce","softBounce","deferred","invalid","request").contains(state))
                        System.out.println("DeliveryProbe "+state);
                    if("delivered".equals(state))return;
                }
            }
            System.out.println("DeliveryProbe report ended");
        }catch(Exception e){System.out.println("DeliveryProbe error "+e.getClass().getSimpleName());}
    }
}