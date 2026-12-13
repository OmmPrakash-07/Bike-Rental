package bikerental.config;

import bikerental.dto.*;
import bikerental.model.*;
import bikerental.repository.*;
import bikerental.service.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.*;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@Profile("render")
public record RentalCheck(JdbcTemplate db, TransactionTemplate tx, UserAccountRepository users,
        BookingRepository bookings, BikeRepository bikes, PasswordEncoder encoder,
        EmailOtpService mail, BookingService rentals) {
    @EventListener(ApplicationReadyEvent.class)
    public void start(){
        Thread t=new Thread(this::run,"rental-check");
        t.setDaemon(true);
        t.start();
    }
    private void run(){
        String email=System.getenv("RENTAL_TEST_MAIL");
        if(email==null||email.isBlank()){System.out.println("RentalCheck recipient missing");return;}
        String task="checkout-smoke-20261214";
        boolean done=db.queryForObject("SELECT COUNT(*) FROM rental_migration_history WHERE task=?",Long.class,task)>0;
        System.out.println("RentalCheck previously attempted="+done);
        String phone="0000000007"; if(!done){
        db.update("INSERT INTO rental_migration_history(task) VALUES (?)",task);
        try {
            if(users.existsByEmailIgnoreCase(email)||users.existsByPhone(phone))throw new IllegalStateException();
            tx.executeWithoutResult(status->{
                status.setRollbackOnly();
                class FixtureMail extends EmailOtpService {
                    String code;
                    FixtureMail(){super("","","",new tools.jackson.databind.ObjectMapper());}
                    public void sendVerificationOtp(UserAccount u,String c,long m){mail.sendVerificationOtp(u,c,m);code=c;}
                    public void sendResetOtp(UserAccount u,String c,long m){mail.sendResetOtp(u,c,m);code=c;}
                }
                var fixture=new FixtureMail();
                var accounts=new UserAccountService(users,bookings,encoder,fixture,5,60,5);
                accounts.signup(new UserSignupRequest("Delivery test",email,phone,"T9"+UUID.randomUUID()));
                System.out.println("RentalCheck signup sent");
                var user=accounts.verifyEmail(new EmailOtpVerifyRequest(email,fixture.code));
                accounts.requestReset(email);
                String next="T7"+UUID.randomUUID();
                accounts.resetPassword(email,fixture.code,next);
                users.flush();
                accounts.authenticate(new UserLoginRequest(email,next));
                System.out.println("RentalCheck reset and login passed");
                var b=new Booking();
                b.setBikeId(bikes.findAll().stream().filter(Bike::isAvailable).findFirst().orElseThrow().getId());
                b.setDate(LocalDate.now().plusDays(43).toString());
                b.setRentalType("DAILY"); b.setDurationDays(1);
                var saved=rentals.createBooking(b,user.getId());
                bookings.flush();
                if(!"CANCELLED".equals(rentals.cancelBooking(saved.getId(),user.getId()).getStatus()))throw new IllegalStateException();
                bookings.flush();
                System.out.println("RentalCheck booking and cancellation passed");
            });
        } catch(Exception e){System.out.println("RentalCheck fixture stopped "+e.getClass().getSimpleName());}
        }\n        System.out.println("RentalCheck no fixture rows="+(!users.existsByEmailIgnoreCase(email)&&!users.existsByPhone(phone)&&db.queryForObject("select count(*) from booking where phone=?",Long.class,phone)==0));
        try{
            var cloud=ProviderSettings.cloud(System.getenv("CLOUDINARY_URL"));
            String id="bike-rental/test-"+UUID.randomUUID();
            var options=com.cloudinary.utils.ObjectUtils.asMap("public_id",id,"overwrite",false);
            byte[] data=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
            var image=cloud.uploader().upload(data,options);
            System.out.println("RentalCheck photo uploaded="+id.equals(image.get("public_id")));
            var result=cloud.uploader().destroy(id,com.cloudinary.utils.ObjectUtils.asMap("invalidate",true));
            System.out.println("RentalCheck photo removed="+result.get("result"));
        }catch(Exception e){System.out.println("RentalCheck photo error "+e.getClass().getSimpleName());}
    }
}