package bikerental.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import bikerental.model.Booking;
import bikerental.model.Coupon;
import bikerental.repository.CouponRepository;
import bikerental.service.BookingService;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingService service;

    private final CouponRepository coupons;
    public BookingController(BookingService service, CouponRepository coupons) {
        this.coupons = coupons;
        this.service = service;
    }

    @PostMapping
    public Booking addBooking(@RequestBody Booking booking, @AuthenticationPrincipal Jwt jwt) {
        return service.createBooking(booking, userId(jwt));
    }

    @GetMapping("/my")
    public List<Booking> getMyBookings(@AuthenticationPrincipal Jwt jwt) {
        return service.getBookingsForUser(userId(jwt));
    }

    @GetMapping
    public List<Booking> getBookings() {
        return service.getAllBookings();
    }

    @GetMapping("/{id}")
    public Booking getBooking(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        if (hasScope(jwt, "admin")) {
            return service.getBooking(id);
        }
        return service.getBookingForUser(id, userId(jwt));
    }

    @PutMapping("/{id}/approve")
    public Booking approveBooking(@PathVariable Long id) {
        return service.approveBooking(id);
    }

    @PutMapping("/{id}/reject")
    public Booking rejectBooking(@PathVariable Long id) {
        return service.rejectBooking(id);
    }

    @DeleteMapping("/clear")
    public void clearAllBookings() {
        service.clearAllBookings();
    }

    private Long userId(Jwt jwt) {
        return Long.valueOf(jwt.getSubject());
    }

    private boolean hasScope(Jwt jwt, String scope) {
        String scopes = jwt.getClaimAsString("scope");
        return scopes != null && List.of(scopes.split(" ")).contains(scope);
    }

    @PutMapping("/{id}/cancel")
    public Booking cancel(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt,@RequestBody(required=false) Reason why) {
        return service.cancelBooking(id,userId(jwt),why==null?null:why.reason());
    }

    @PutMapping("/{id}/paid")
    public Booking recordPayment(@PathVariable Long id) {
        return service.recordPickupPayment(id);
    }

    public record ReviewInput(Integer rating, String comment) {}

    @GetMapping("/reviews")
    public List<BookingService.Review> reviews() {
        return service.reviews();
    }

    @PostMapping("/{id}/review")
    public BookingService.Review review(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt,
                                        @RequestBody ReviewInput input) {
        return service.review(id, userId(jwt), input.rating(), input.comment());
    }

    @GetMapping("/manage/coupons")
    public List<Coupon> listCoupons() { return coupons.findAll(); }

    @PutMapping("/manage/coupons")
    public Coupon saveCoupon(@RequestBody Coupon c) {
        if (c.code==null || !c.code.matches("[A-Z0-9_-]{3,24}") || c.expiresOn==null ||
            c.percentOff==null || c.percentOff<1 || c.percentOff>99 ||
            (c.enabled && !c.valid(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")))))
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "Check coupon details");
        return coupons.save(c);
    }

    @GetMapping("/coupon/{code}")
    public Coupon checkCoupon(@PathVariable String code) { return service.validCoupon(code); }

    public record Maintenance(Boolean enabled) {}
    @PutMapping("/manage/maintenance/{id}")
    public bikerental.model.Bike maintenance(@PathVariable Long id, @RequestBody Maintenance change) {
        if (change.enabled()==null) throw new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.BAD_REQUEST);
        return service.maintenance(id,change.enabled());
    }

    public record ChangeDate(java.time.LocalDate date, String previousDate) {}
    public record Cash(Integer amount,String code,Boolean checked) {}
    public record Pass(String agreement,String phone) {}

    @PutMapping("/{id}/pass")
    public org.springframework.http.ResponseEntity<?> issue(@PathVariable Long id,@AuthenticationPrincipal Jwt jwt,@RequestBody Pass input){
        var code=service.issuePass(id,userId(jwt),input.agreement(),input.phone());
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
            .body(java.util.Map.of("code",code));
    }

    @GetMapping("/manage/{id}/emergency")
    public org.springframework.http.ResponseEntity<?> contact(@PathVariable Long id){
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
            .body(java.util.Map.of("phone",java.util.Objects.toString(service.emergency(id),"")));
    }

    @GetMapping("/calendar/{bikeId}")
    public List<BookingService.CalendarDay> calendar(@PathVariable Long bikeId) {
        return service.calendar(bikeId);
    }

    @PutMapping("/{id}/reschedule")
    public Booking reschedule(@PathVariable Long id, @RequestBody ChangeDate change, @AuthenticationPrincipal Jwt jwt) {
        return service.reschedule(id,userId(jwt),change.date(),change.previousDate());
    }

    private org.springframework.http.ResponseEntity<?> handover(java.util.function.Supplier<Booking> action) {
        try {
            return org.springframework.http.ResponseEntity.ok(action.get());
        } catch (org.springframework.web.server.ResponseStatusException ex) {
            if (ex.getStatusCode().value()!=409 || ex.getReason()==null) throw ex;
            return org.springframework.http.ResponseEntity.status(409).body(java.util.Map.of("message",ex.getReason()));
        }
    }

    @PutMapping("/manage/{id}/pickup")
    public org.springframework.http.ResponseEntity<?> pickup(@PathVariable Long id, @RequestBody Cash cash) {
        return handover(() -> service.pickup(id,cash.amount(),cash.code(),Boolean.TRUE.equals(cash.checked())));
    }

    @PutMapping("/manage/{id}/return")
    public org.springframework.http.ResponseEntity<?> finish(@PathVariable Long id, @RequestBody Cash cash) {
        return handover(() -> service.finish(id,cash.amount()));
    }

    @PutMapping("/manage/{id}/refund")
    public org.springframework.http.ResponseEntity<?> refund(@PathVariable Long id) { return handover(() -> service.refund(id)); }


    public record Reason(String reason){}
    public record Extension(Integer hours,Boolean approve,Integer quote){}
    @PutMapping("/{id}/extend")
    public org.springframework.http.ResponseEntity<?> extend(@PathVariable Long id,@AuthenticationPrincipal Jwt jwt,@RequestBody Extension x){
        return handover(()->service.extend(id,java.util.Objects.requireNonNull(userId(jwt)),x.hours(),null,null));
    }
    @PutMapping("/manage/{id}/extension")
    public org.springframework.http.ResponseEntity<?> decide(@PathVariable Long id,@RequestBody Extension x){
        return handover(()->service.extend(id,null,null,x.approve(),x.quote()));
    }


    @GetMapping("/fleet-availability")
    public List<Long> fleetAvailability(
            @org.springframework.web.bind.annotation.RequestParam java.time.LocalDate date,
            @org.springframework.web.bind.annotation.RequestParam boolean daily,
            @org.springframework.web.bind.annotation.RequestParam int duration) {
        return service.fleetAvailability(date,daily,duration);
    }

}
