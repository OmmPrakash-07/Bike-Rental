package bikerental.security;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="rental_login_events",indexes=@Index(columnList="principal_key,id"))
public class LoginEvent {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @Column(name="principal_key") String principalKey;
    boolean successful;
    Instant recordedAt;
    protected LoginEvent(){}
    LoginEvent(String key,boolean successful){
        this.principalKey=key;
        this.successful=successful;
        recordedAt=Instant.now();
    }
}
