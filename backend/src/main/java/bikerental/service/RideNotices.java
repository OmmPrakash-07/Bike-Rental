package bikerental.service;

import bikerental.repository.BookingRepository;
import java.time.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@EnableScheduling
public class RideNotices {
    private final BookingRepository bookings;
    private final UserAccountService users;
    private final EmailOtpService mail;
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    public RideNotices(BookingRepository bookings, UserAccountService users, EmailOtpService mail) {
        this.bookings=bookings;
        this.users=users;
        this.mail=mail;
    }

    @Scheduled(fixedDelay=60000, initialDelayString="${app.notices.delay:10000}")
    public void dispatch() {
        var now=LocalDateTime.now(ZONE);
        for (var b: bookings.dueNotices(now,now.plusHours(2),PageRequest.of(0,30))) {
            String stage=b.noticeStage();
            boolean reminder="REMIND".equals(stage);
            // Claim before contacting Brevo. A timeout may mean the provider already accepted it.
            if (bookings.moveNotice(b.getId(),stage,"SENDING")!=1) continue;
            try {
                var account=users.getRequiredUser(b.getUserId());
                if (!b.getStartDateTime().isAfter(LocalDateTime.now(ZONE))) {
                    bookings.moveNotice(b.getId(),"SENDING","EXPIRED");
                    continue;
                }
                mail.sendRide(account,b,reminder);
                boolean later=!reminder && b.getStartDateTime().isAfter(LocalDateTime.now(ZONE).plusHours(2));
                bookings.moveNotice(b.getId(),"SENDING",later?"REMIND":"DONE");
            } catch (RuntimeException error) {
                bookings.moveNotice(b.getId(),"SENDING","FAILED");
                System.err.println("Booking email requires review for booking "+b.getId()+" stage "+stage);
            }
        }
    }
}
