package bikerental.push;

import java.net.http.*;
import java.security.*;
import java.time.*;
import static java.nio.charset.StandardCharsets.US_ASCII;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import bikerental.repository.UserAccountRepository;

@Service
public class PushDelivery {
    private final PushStore store;
    private final UserAccountRepository users;
    private final HttpClient sender=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    public PushDelivery(PushStore store,UserAccountRepository users){this.store=store;this.users=users;}
    public HttpRequest request(String address) throws GeneralSecurityException {
        var endpoint=PushController.endpoint(address);
        var keys=store.identity();
        long exp=Instant.now().plusSeconds(1800).getEpochSecond();
        String claims="{\"aud\":\"https://"+endpoint.getHost()+"\",\"exp\":"+exp+",\"sub\":\"https://bike-rental-phi.vercel.app/about.html\"}";
        String data=PushStore.url("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(US_ASCII))+"."+PushStore.url(claims.getBytes(US_ASCII));
        var signature=Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initSign(store.privateKey(keys));signature.update(data.getBytes(US_ASCII));
        String authorization="vapid t="+data+"."+PushStore.url(signature.sign())+", k="+keys.publicValue;
        return HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(6))
            .header("TTL","1800").header("Authorization",authorization)
            .POST(HttpRequest.BodyPublishers.noBody()).build();
    }
    @Scheduled(fixedDelay=60000,initialDelayString="${app.notices.delay:10000}")
    public void check(){
        for(var d:store.devices()){
            try{
                if(users.activeSessionVersion(d.owner).orElse(-1L)!=d.sessionVersion){
                    store.acknowledge(d,null);continue;
                }
                var current=store.snapshot(d.owner);
                if(current.equals(d.snapshot))continue;
                int status=sender.send(request(d.endpoint),HttpResponse.BodyHandlers.discarding()).statusCode();
                if(status==404||status==410)store.acknowledge(d,null);
                else if(status/100==2)store.acknowledge(d,current);
                else System.err.println("Booking notification delivery status "+status);
            }catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            catch(Exception e){System.err.println("Booking notification delivery deferred");}
        }
    }
}
