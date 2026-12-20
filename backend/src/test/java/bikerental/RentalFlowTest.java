package bikerental;

import bikerental.service.EmailOtpService;
import java.net.*;
import java.net.http.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "spring.jpa.properties.hibernate.session_factory.statement_inspector=bikerental.RentalFlowTest$LockCheck",
    "app.notices.delay=3600000","app.pending.expiry=true",
    "spring.datasource.url=jdbc:h2:mem:rental;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=USER,DATE",
    "spring.datasource.username=sa","spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.jpa.hibernate.ddl-auto=create-drop",
    "app.admin.username=fixture","app.admin.password=fixture-only",
    "app.jwt.secret=fixture-only-signing-key-0000000000000000000000","CLOUDINARY_URL=invalid-test-value"
})
public class RentalFlowTest {
    public static class LockCheck implements org.hibernate.resource.jdbc.spi.StatementInspector {
        public String inspect(String sql) {
            if(sql.toLowerCase(Locale.ROOT).replaceAll("\\s+"," ").contains("for update of "))
                throw new IllegalStateException("TiDB requires unqualified FOR UPDATE");
            return sql;
        }
    }
    @org.springframework.beans.factory.annotation.Autowired bikerental.push.PushDelivery pushDelivery;
    @LocalServerPort int port;
    @MockitoBean EmailOtpService mail;
    final HttpClient http = HttpClient.newHttpClient();
    final ObjectMapper json = new ObjectMapper();

    HttpRequest.Builder request(String path,String token) {
        var b=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path));
        if(token!=null)b.header("Authorization","Bearer "+token);
        return b;
    }

    JsonNode api(String method,String path,String token,Object body,int status) throws Exception {
        var req=request("/api/"+path,token).header("Content-Type","application/json")
            .method(method,body==null?HttpRequest.BodyPublishers.noBody():
                HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var res=http.send(req,HttpResponse.BodyHandlers.ofString());
        assertEquals(status,res.statusCode(),method+" "+path);
        return (status==200 || (status==409 && path.endsWith("/pickup")))?json.readTree(res.body()):null;
    }

    String admin() throws Exception {
        return api("POST","auth/login",null,Map.of("username","fixture","password","fixture-only"),200).get("token").asString();
    }

    String customer(String name,String phone) throws Exception {
        var otp=new AtomicReference<String>();
        doAnswer(i->{otp.set(i.getArgument(1));return null;}).when(mail).sendVerificationOtp(any(),anyString(),anyLong());
        String email=name+"@example.com";
        var login=Map.of("email",email,"password","Fixture12345");
        api("POST","user-auth/signup",null,Map.of("email",email,"password","Fixture12345","fullName",name,"phone",phone),200);
        api("POST","user-auth/login",null,login,403);
        assertTrue(otp.get().matches("[0-9]{6}"));
        api("POST","user-auth/verify-email",null,Map.of("email",email,"otp",otp.get()),200);
        return api("POST","user-auth/login",null,login,200).get("token").asString();
    }

    @Test void photoSurvivesProviderFailure() throws Exception {
        byte[] png=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
        var body=HttpRequest.BodyPublishers.concat(
            HttpRequest.BodyPublishers.ofString("--img\r\nContent-Disposition: form-data; name=\"file\"; filename=\"photo.png\"\r\nContent-Type: image/png\r\n\r\n"),
            HttpRequest.BodyPublishers.ofByteArray(png),HttpRequest.BodyPublishers.ofString("\r\n--img--\r\n"));
        var res=http.send(request("/api/bikes/upload",admin()).header("Content-Type","multipart/form-data; boundary=img")
            .POST(body).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,res.statusCode());
        assertTrue(res.body().startsWith("catalog/"));
        assertArrayEquals(png,http.send(request("/uploads/"+res.body(),null).GET().build(),HttpResponse.BodyHandlers.ofByteArray()).body());
    }

    @Test void loginBookingAndIsolation() throws Exception {
        String manager=admin(), first=customer("Amina","9000000001"), second=customer("Rahul","9000000002");
        var bike=Map.of("name","Test bike","type","Bike","modelYear",2024,"fuelType","PETROL","pricePerDay",600,"pricePerHour",100);
        api("POST","bikes",first,bike,403);
        long id=api("POST","bikes",manager,bike,200).get("id").asLong();
        String day=LocalDate.now().plusDays(4).toString();
        var slot=Map.of("bikeId",id,"date",day,"rentalType","HOURLY","pickupTime","10:00","durationHours",2);
        api("PUT","bikes/"+id+"/unavailable",manager,null,200);
        String fleet="bookings/fleet-availability?date="+day+"&duration=1&daily=";
        assertFalse(java.util.Arrays.stream(json.convertValue(api("GET",fleet+"true",null,null,200),long[].class)).anyMatch(v->v==id));
        api("GET","bookings/fleet-availability?date="+day+"&duration=13&daily=false",null,null,400);
        api("POST","bookings",first,slot,409);
        api("PUT","bikes/"+id+"/available",manager,null,200);
        assertTrue(java.util.Arrays.stream(json.convertValue(api("GET",fleet+"true",null,null,200),long[].class)).anyMatch(v->v==id));
        var booking=api("POST","bookings",first,slot,200);
        assertFalse(java.util.Arrays.stream(json.convertValue(api("GET",fleet+"true",null,null,200),long[].class)).anyMatch(v->v==id));
        assertTrue(java.util.Arrays.stream(json.convertValue(api("GET",fleet+"false",null,null,200),long[].class)).anyMatch(v->v==id));
        String path="bookings/"+booking.get("id").asLong();
        api("GET",path,second,null,404);
        api("GET",path,first,null,200);
        api("POST","bookings",second,slot,409);
        api("PUT",path+"/paid",manager,null,409);
        api("PUT",path+"/cancel",second,null,404);
        api("PUT",path+"/cancel",manager,null,403);
        api("PUT",path+"/approve",manager,null,200);
        api("POST","bookings",second,Map.of("bikeId",id,"date",day,"rentalType","DAILY","durationDays",1),409);
        api("PUT",path+"/cancel",first,null,409);
        api("PUT",path+"/paid",first,null,403);
        assertFalse(api("PUT",path+"/paid",manager,null,200).get("paidAt").isNull());
        api("PUT",path+"/paid",manager,null,409);
        var adjacent=api("POST","bookings",second,Map.of("bikeId",id,"date",day,"rentalType","HOURLY","pickupTime","12:00","durationHours",1),200);
        api("PUT","bookings/"+adjacent.get("id").asLong()+"/reject",manager,null,200);
        var overnight=api("POST","bookings",first,Map.of("bikeId",id,"date",day,"rentalType","HOURLY","pickupTime","20:00","durationHours",3),200);
        assertEquals(1200.0,overnight.get("totalAmount").asDouble(),0.01);
    }

    @Test void resetRevokesSessionsAndCodeIsSingleUse() throws Exception {
        String token=customer("Robin","9000000003");
        var otp=new AtomicReference<String>();
        doAnswer(i->{otp.set(i.getArgument(1));return null;}).when(mail).sendResetOtp(any(),anyString(),anyLong());
        String email="robin@example.com";
        api("POST","user-auth/forgot-password",null,Map.of("email","unknown@example.com"),200);
        assertNull(otp.get());
        api("POST","user-auth/forgot-password",null,Map.of("email",email),200);
        api("POST","user-auth/forgot-password",null,Map.of("email",email),200);
        verify(mail,times(1)).sendResetOtp(any(),anyString(),anyLong());
        String password="NewFixture987";
        var reset=Map.of("email",email,"otp",otp.get(),"password",password);
        String wrong=otp.get().equals("000000")?"111111":"000000";
        api("POST","user-auth/reset-password",null,Map.of("email",email,"otp",wrong,"password",password),400);
        api("POST","user-auth/reset-password",null,reset,200);
        api("POST","user-auth/reset-password",null,reset,400);
        api("GET","bookings/my",token,null,401);
        api("POST","user-auth/login",null,Map.of("email",email,"password","Fixture12345"),401);
        String fresh=api("POST","user-auth/login",null,Map.of("email",email,"password",password),200).get("token").asString();
        var events=api("GET","access/history",fresh,null,200);
        assertTrue(events.get(0).get("success").asBoolean());
        assertFalse(events.get(1).get("success").asBoolean());
        api("POST","access/revoke",fresh,Map.of(),200);
        api("GET","access/history",fresh,null,401);
    }

    @Test void cancelReleasesSlot() throws Exception {
        String manager=admin(), owner=customer("Casey","9000000004");
        var bike=Map.of("name","Cancel fixture","type","Bike","modelYear",2024,"fuelType","PETROL","pricePerDay",600,"pricePerHour",100);
        long id=api("POST","bikes",manager,bike,200).get("id").asLong();
        var slot=Map.of("bikeId",id,"date",LocalDate.now().plusDays(7).toString(),"rentalType","DAILY","durationDays",1);
        String path="bookings/"+api("POST","bookings",owner,slot,200).get("id").asLong();
        var cancelled=api("PUT",path+"/cancel",owner,Map.of("reason","Plans changed"),200);
        assertEquals("CANCELLED",cancelled.get("status").asString());
        assertEquals("Plans changed",cancelled.get("cancellationReason").asString());
        api("PUT",path+"/cancel",owner,null,409);
        api("PUT",path+"/approve",manager,null,409);
        api("POST","bookings",owner,slot,200);
    }

    @org.springframework.beans.factory.annotation.Autowired
    bikerental.repository.BookingRepository records;

    @Test void reviewPrivacyAndEligibility() throws Exception {
        String owner=customer("Revi","9000000098"), other=customer("Else","9000000099");
        long bikeId=api("POST","bikes",admin(),Map.of("name","ReviewRide","type","Bike","modelYear",2024,"fuelType","PETROL","pricePerDay",800,"pricePerHour",100),200).get("id").asLong();
        var ride=api("POST","bookings",owner,Map.of("bikeId",bikeId,"date",LocalDate.now().plusDays(5).toString(),
                "rentalType","DAILY","durationDays",1,"rideRating",5),200);
        long id=ride.get("id").asLong();
        String path="bookings/"+id+"/review";
        var review=Map.of("rating",4,"comment","Smooth ride");
        api("POST",path,other,review,404);
        api("POST",path,owner,review,409);
        var booking=records.findById(id).orElseThrow();
        assertNull(booking.getRideRating());
        booking.setStatus("COMPLETED");
        records.save(booking);
        api("POST",path,owner,Map.of("rating",6),400);
        api("POST",path,owner,review,200);
        api("POST",path,owner,review,409);
        var visible=api("GET","bookings/reviews",null,null,200).get(0);
        assertEquals(3,visible.size());
        assertEquals("Smooth ride",visible.get("comment").asString());
    }

    @org.springframework.beans.factory.annotation.Autowired
    bikerental.service.RideNotices notices;

    @Test void operationsAndNotifications() throws Exception {
        String manager=admin(), owner=customer("Morgan","9000000077");
        long id=api("POST","bikes",manager,Map.of("name","Operations bike","type","Bike","modelYear",2024,
                "fuelType","PETROL","pricePerDay",800,"pricePerHour",100),200).get("id").asLong();
        String ops="bookings/manage/", maintenance=ops+"maintenance/"+id;
        Map<String,Boolean> on=Map.of("enabled",true);
        var slot=Map.of("bikeId",id,"date",LocalDate.now().plusDays(6).toString(),"rentalType","DAILY","durationDays",1,"couponCode","SAVE20");
        api("PUT",maintenance,owner,on,403);
        assertFalse(api("PUT",maintenance,manager,on,200).get("available").asBoolean());
        api("POST","bookings",owner,slot,409);
        api("PUT",maintenance,manager,Map.of("enabled",false),200);
        api("POST","bookings",owner,slot,400);
        var deal=Map.of("code","SAVE20","enabled",true,"percentOff",20,"expiresOn",LocalDate.now().plusDays(4).toString());
        api("PUT",ops+"coupons",owner,deal,403);
        api("PUT",ops+"coupons",manager,deal,200);
        api("GET","bookings/coupon/SAVE20",owner,null,200);
        var b=api("POST","bookings",owner,slot,200);
        assertEquals(640,b.get("totalAmount").asDouble(),0.01);
        api("PUT",maintenance,manager,on,409);
        long bookingId=b.get("id").asLong();
        api("PUT","bookings/"+bookingId+"/approve",manager,null,200);
        notices.dispatch(); notices.dispatch();
        verify(mail,times(1)).sendRide(any(),argThat(x->x.getId().equals(bookingId)),eq(false));
        var booked=records.findById(bookingId).orElseThrow();
        booked.setStartDateTime(java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Kolkata")).plusHours(1));
        records.save(booked);
        notices.dispatch(); notices.dispatch();
        verify(mail,times(1)).sendRide(any(),argThat(x->x.getId().equals(bookingId)),eq(true));
    }

    @Test void throttleExpiresAndSeparatesActions() {
        var now = new java.util.concurrent.atomic.AtomicLong();
        var limits = new bikerental.controller.AuthLimits(now::get);
        limits.check("login"," Test@example.com ",1);
        var failure = assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> limits.check("login","test@example.com",1));
        assertEquals(429, failure.getStatusCode().value());
        limits.check("send","test@example.com",1);
        limits.check("login","other@example.com",1);
        now.set(java.util.concurrent.TimeUnit.MINUTES.toNanos(1));
        limits.check("login","test@example.com",1);
    }

    @Test void rateLimitsUnknownAccountsWithoutSendingMail() throws Exception {
        for (int i=0; i<5; i++)
            api("POST","user-auth/forgot-password",null,Map.of("email","rate@example.com"),i<4?200:429);
        for (int i=0; i<13; i++)
            api("POST","auth/login",null,Map.of("username","other-fixture","password","invalid"),i<12?401:429);
        verifyNoInteractions(mail);
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="RENTAL_BROWSER_TEST",matches="true")
    void browserSignIn() throws Exception {
        String rider = customer("Rider","9000000091");
        api("GET","bookings",rider,null,403);
        api("GET","users/me",admin(),null,403);
        var test = new ProcessBuilder("node","login-smoke.cjs",Integer.toString(port)).inheritIO().start();
        try {
            assertTrue(test.waitFor(100,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(0,test.exitValue());
        } finally { test.destroyForcibly(); }
    }

    @Test void changeDateAndTrackReturn() throws Exception {
        String mgr=admin(), rider=customer("Rina","9000000065"), stranger=customer("Arun","9000000066");
        long bike=api("POST","bikes",mgr,Map.of("name","Trip Bike","type","Bike","modelYear",2024,"fuelType","PETROL","pricePerDay",500,"pricePerHour",90),200).get("id").asLong();
        var today=LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        String first=today.plusDays(5).toString(), second=today.plusDays(7).toString();
        var order=api("POST","bookings",rider,Map.of("bikeId",bike,"rentalType","DAILY","durationDays",1,"date",first),200);
        long id=order.get("id").asLong();
        String path="bookings/"+id, manage="bookings/manage/"+id;
        var cal=api("GET","bookings/calendar/"+bike,rider,null,200);
        assertEquals(91,cal.size());
        assertEquals("Booked",cal.get(5).get("state").asString());
        assertEquals(2,cal.get(5).size());
        var move=Map.of("previousDate",first,"date",second);
        api("PUT",path+"/reschedule",stranger,move,404);
        api("PUT",path+"/reschedule",mgr,move,403);
        var changed=api("PUT",path+"/reschedule",rider,move,200);
        assertEquals(second,changed.get("date").asString());
        assertEquals(500,changed.get("totalAmount").asDouble(),0.01);
        api("PUT",path+"/reschedule",rider,move,409);
        var other=api("POST","bookings",stranger,Map.of("bikeId",bike,"date",first,"rentalType","HOURLY","pickupTime","10:00","durationHours",1),200);
        assertEquals("Hours only",api("GET","bookings/calendar/"+bike,rider,null,200).get(5).get("state").asString());
        api("PUT",path+"/reschedule",rider,Map.of("previousDate",second,"date",first),409);
        assertEquals(second,api("GET",path,rider,null,200).get("date").asString());
        var expired=records.findById(other.get("id").asLong()).orElseThrow();
        expired.deadline(today.minusDays(1).atStartOfDay());
        records.save(expired);
        assertEquals(1,records.expirePending(today.atStartOfDay()));
        assertEquals("EXPIRED",records.findById(expired.getId()).orElseThrow().getStatus());
        api("PUT",path+"/approve",mgr,null,200);
        api("PUT",path+"/reschedule",rider,Map.of("previousDate",second,"date",first),409);
        var cash=Map.of("amount",200);
        api("PUT",manage+"/pickup",rider,cash,403);
        api("PUT",manage+"/pickup",mgr,cash,409);
        api("PUT",path+"/paid",mgr,null,200);
        api("PUT",manage+"/pickup",mgr,cash,409);
        var b=records.findById(id).orElseThrow();
        var now=java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Kolkata")).withNano(0);
        b.setStartDateTime(now.plusMinutes(35));
        b.setEndDateTime(now.plusHours(5));
        records.save(b);
        assertTrue(api("PUT",manage+"/pickup",mgr,cash,409).get("message").asString().contains("Pickup opens"));
        b.setStartDateTime(now.plusMinutes(20));
        records.save(b);
        expired.setStatus("APPROVED");
        expired.setStartDateTime(now.minusHours(1));
        expired.setEndDateTime(now.plusMinutes(10));
        records.save(expired);
        assertTrue(api("PUT",manage+"/pickup",mgr,cash,409).get("message").asString().contains("overlaps"));
        expired.setStatus("COMPLETED");
        records.save(expired);
        records.save(b);
        String inspection=manage+"/inspection/pickup";
        api("GET",inspection,rider,null,403);
        api("GET",inspection,mgr,null,204);
        var image=new java.awt.image.BufferedImage(10,10,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image,"jpeg",bytes);
        var report=Map.of("keysChecked",true,"fuelChecked",true,"conditionChecked",true,"notes","Private scratch","photo",Base64.getEncoder().encodeToString(bytes.toByteArray()));
        api("PUT",inspection,rider,report,403);
        api("PUT",inspection,mgr,report,204);
        api("PUT",inspection,mgr,report,409);
        assertTrue(api("GET",inspection,mgr,null,200).get("photo").asString().length()>20);
        assertFalse(api("GET",path,rider,null,200).toString().contains("Private scratch"));
        api("PUT",manage+"/pickup",mgr,Map.of("amount",-1),400);
        var accept=Map.of("agreement","v1","phone","9000000001");
        api("PUT",path+"/pass",stranger,accept,404);
        api("PUT",path+"/pass",rider,Map.of("agreement",""),400);
        var oldCode=api("PUT",path+"/pass",rider,accept,200).get("code").asString();
        var code=api("PUT",path+"/pass",rider,accept,200).get("code").asString();
        assertFalse(api("GET",path,rider,null,200).toString().contains("9000000001"));
        api("PUT",manage+"/pickup",mgr,cash,409);
        api("PUT",manage+"/pickup",mgr,Map.of("amount",200,"code",oldCode,"checked",true),409);
        api("PUT",manage+"/pickup",mgr,Map.of("amount",200,"code",code),409);
        api("PUT",manage+"/pickup",mgr,Map.of("amount",200,"code",code,"checked",true),200);
        api("GET",manage+"/emergency",stranger,null,403);
        assertEquals("9000000001",api("GET",manage+"/emergency",mgr,null,200).get("phone").asString());
        api("PUT",path+"/pass",rider,accept,409);
        api("PUT","bookings/assistant",mgr,Map.of("question","payment"),403);
        assertEquals("",api("PUT","bookings/assistant",rider,Map.of("question","@"),200).get("answer").asString());
        var handed=records.findById(id).orElseThrow();
        assertTrue(handed.getPickedUpAt().isBefore(handed.getStartDateTime()));
        assertEquals(b.getEndDateTime(),handed.getEndDateTime());
        assertEquals(b.getTotalAmount(),handed.getTotalAmount());
        var extra=Map.of("hours",2);
        api("PUT",path+"/extend",stranger,extra,404);
        api("PUT",path+"/extend",rider,Map.of("hours",25),400);
        api("PUT",path+"/extend",rider,extra,200);
        assertEquals(b.getEndDateTime(),records.findById(id).orElseThrow().getEndDateTime());
        var agree=Map.of("approve",true,"quote",80);
        api("PUT",manage+"/extension",rider,agree,403);
        expired.setStatus("APPROVED");
        expired.setStartDateTime(b.getEndDateTime());
        expired.setEndDateTime(b.getEndDateTime().plusHours(1));
        records.save(expired);
        api("PUT",manage+"/extension",mgr,agree,409);
        expired.setStatus("COMPLETED");
        records.save(expired);
        api("PUT",manage+"/extension",mgr,agree,200);
        api("PUT",manage+"/extension",mgr,agree,409);
        var extended=records.findById(id).orElseThrow();
        assertEquals(80,extended.getExtensionQuote());
        assertEquals(b.getTotalAmount(),extended.getTotalAmount());
        assertEquals(b.getEndDateTime().plusHours(2),extended.getEndDateTime());
        api("PUT",manage+"/pickup",mgr,cash,409);
        api("PUT",manage+"/refund",mgr,null,409);
        api("PUT",manage+"/return",mgr,cash,409);
        var returned=api("PUT",manage+"/return",mgr,Map.of("amount",0),200);
        assertEquals("",api("GET",manage+"/emergency",mgr,null,200).get("phone").asString());
        assertEquals("COMPLETED",returned.get("status").asString());
        api("PUT",manage+"/refund",mgr,null,200);
        api("PUT",manage+"/refund",mgr,null,409);
    }

    @Test void dashboardAccessAndExpenses() throws Exception {
        var manager=admin();
        var customer=customer("Nila","9000000164");
        var day=LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        String base="bookings/manage/dashboard", report=base+"?month="+java.time.YearMonth.from(day);
        api("GET",report,customer,null,403);
        api("GET","access/admin/status",customer,null,403);
        api("GET","push/key",manager,null,403);
        assertEquals(87,api("GET","push/key",customer,null,200).get("key").asString().length());
        api("POST","push/device",customer,Map.of("operation","enable","endpoint","https://example.org/test"),400);
        String fake="https://fcm.googleapis.com/fcm/send/fixture-token-not-a-real-endpoint";
        assertTrue(api("POST","push/device",customer,Map.of("operation","enable","endpoint",fake),200).get("enabled").asBoolean());
        var signed=pushDelivery.request(fake);
        assertEquals(0,signed.bodyPublisher().orElseThrow().contentLength());
        assertTrue(signed.headers().firstValue("Authorization").orElseThrow().startsWith("vapid t="));
        assertFalse(api("POST","push/device",customer,Map.of("operation","disable","endpoint",fake),200).get("enabled").asBoolean());
        long bike=api("POST","bikes",manager,Map.of("name","Ledger bike","type","Bike","modelYear",2024,
                "fuelType","PETROL","pricePerDay",600,"pricePerHour",90),200).get("id").asLong();
        var expense=Map.of("category","FUEL","day",day.toString(),"cost",201.75,"litres",2,"vehicleId",bike,"note","Fill");
        api("POST",base+"/expenses",customer,expense,403);
        api("POST",base+"/expenses",manager,Map.of("category","OTHER","day",day.toString(),"note","Bad","cost",-1),400);
        api("POST",base+"/expenses",manager,expense,200);
        var order=Map.of("bikeId",bike,"date",day.plusDays(3).toString(),"rentalType","DAILY","durationDays",1);
        var b=api("POST","bookings",customer,order,200);
        String access=base+"/customers/"+b.get("userId").asLong();
        var block=Map.of("blocked",true,"reason","Manual review");
        api("PUT",access,customer,block,403);
        api("PUT",access,manager,block,200);
        var data=api("GET",report,manager,null,200);
        assertTrue(data.get("entries").toString().contains("201.75"));
        assertTrue(data.get("entries").toString().contains("ACTION"));
        assertTrue(data.get("blocked").toString().contains("Manual review"));
        String path="bookings/"+b.get("id").asLong();
        api("GET",path,customer,null,200);
        var change=Map.of("previousDate",day.plusDays(3).toString(),"date",day.plusDays(4).toString());
        api("PUT",path+"/reschedule",customer,change,409);
        api("POST","bookings",customer,Map.of("bikeId",bike,"date",day.plusDays(9).toString(),"rentalType","DAILY","durationDays",1),409);
        api("PUT",access,manager,Map.of("blocked",false,"reason","Review complete"),200);
        api("PUT",path+"/reschedule",customer,change,200);
    }

    @org.springframework.beans.factory.annotation.Autowired bikerental.security.AdminGuard guard;
    @Test void authenticatorLifecycle() throws Exception {
        assertEquals("287082",bikerental.security.AdminGuard.otp("12345678901234567890".getBytes(),1));
        var pending=guard.setup("fixture-only");
        String key=pending.get("secret");
        byte[] seed=new byte[20];
        int offset=0;
        for(char c:key.toCharArray()) {
            int x="ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c);
            for(int i=4;i>=0;i--,offset++) seed[offset/8]|=((x>>i)&1)<<(7-offset%8);
        }
        long step=java.time.Instant.now().getEpochSecond()/30;
        String code=bikerental.security.AdminGuard.otp(seed,step);
        String recovery=pending.get("recovery");
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->guard.confirm("bad"));
        guard.confirm(code);
        try {
            assertEquals(-1,guard.login(true,null));
            assertEquals(-1,guard.login(true,code));
            assertTrue(guard.login(true,bikerental.security.AdminGuard.otp(seed,step+1))>=0);
            assertEquals(-1,guard.login(false,recovery));
        } finally {
            long version=guard.login(true,recovery);
            assertTrue(version>=0);
            guard.revoke();
            assertFalse(guard.valid(version));
        }
    }
}

