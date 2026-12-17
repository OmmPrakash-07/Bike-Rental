package bikerental.push;

import java.util.*;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/push")
public class PushController {
    private final PushStore store;
    private final bikerental.controller.AuthLimits limits=new bikerental.controller.AuthLimits();
    public PushController(PushStore store){this.store=store;}
    public record Device(String endpoint,String operation){}
    static URI endpoint(String address){
        if(address!=null && address.length()<=2048 && address.matches(
           "https://(fcm[.]googleapis[.]com/(fcm/send|wp)/|updates[.]push[.]services[.]mozilla[.]com/wpush/v[12]/|web[.]push[.]apple[.]com/)[A-Za-z0-9_:=.-]{16,1900}"))
            return URI.create(address);
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported notification service");
    }
    @GetMapping("/key")
    public Map<String,String> key() throws java.security.GeneralSecurityException {
        return Map.of("key",store.identity().publicValue);
    }
    @PostMapping("/device")
    public Map<String,Boolean> device(@AuthenticationPrincipal Jwt jwt,@RequestBody Device request){
        limits.check("alerts",jwt.getSubject(),30);
        if(request.operation()==null||!Set.of("enable","disable","check").contains(request.operation()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String endpoint=endpoint(request.endpoint()).toString();
        return Map.of("enabled",store.change(Long.parseLong(jwt.getSubject()),((Number)jwt.getClaim("sv")).longValue(),endpoint,request.operation()));
    }
}
