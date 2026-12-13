package bikerental.config;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("render")
public class ProviderHealth {
    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        Thread t = new Thread(this::check, "provider-health");
        t.setDaemon(true);
        t.start();
    }

    private void check() {
        try {
            String key=ProviderSettings.brevoKey(System.getenv("BREVO_API_KEY"));
            var req=HttpRequest.newBuilder(URI.create("https://api.brevo.com/v3/senders"))
                .header("api-key",key).timeout(Duration.ofSeconds(10)).GET().build();
            var res=HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.ofString());
            boolean active=false;
            if(res.statusCode()==200){
                for(var item:new ObjectMapper().readTree(res.body()).path("senders")){
                    if(item.path("email").asString().equalsIgnoreCase(ProviderSettings.sender(System.getenv("BREVO_SENDER_EMAIL"))))
                        active=item.path("active").asBoolean();
                }
            }
            System.out.println("ProviderHealth Brevo status="+res.statusCode()+" active="+active);
        } catch(Exception ignored){System.out.println("ProviderHealth Brevo unavailable");}
        try {
            var cloud=ProviderSettings.cloud(System.getenv("CLOUDINARY_URL"));
            var result=cloud.api().ping(new java.util.HashMap<>());
            System.out.println("ProviderHealth Cloudinary connected="+ "ok".equals(result.get("status")));
        } catch(IllegalArgumentException ignored){System.out.println("ProviderHealth Cloudinary invalid format");}
          catch(Exception ignored){System.out.println("ProviderHealth Cloudinary connection failed");}
    }
}
