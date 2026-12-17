package bikerental.push;

import jakarta.persistence.*;

@Entity
@Table(name="rental_push_identity")
public class PushKeys {
    @Id Long id=1L;
    String publicValue;
    @Column(length=512) String protectedValue;
    protected PushKeys(){}
}
