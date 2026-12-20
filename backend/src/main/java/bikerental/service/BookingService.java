package bikerental.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import bikerental.dto.BikeAvailabilityResponse;
import bikerental.dto.DailyAvailabilityResponse;
import bikerental.model.Bike;
import bikerental.model.Coupon;
import bikerental.repository.CouponRepository;
import bikerental.model.Booking;
import bikerental.model.UserAccount;
import bikerental.repository.BikeRepository;
import bikerental.repository.BookingRepository;

@Service
public class BookingService {

    private static final Set<String> ACTIVE_STATUSES =
            Set.of("PENDING", "APPROVED");

    private static final ZoneId RENTAL_ZONE =
            ZoneId.of("Asia/Kolkata");

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    /*
     * Shop and pickup-slot timing.
     *
     * Customers may pick up a bike from 08:00 AM through 10:00 PM,
     * on exact one-hour slots only.
     */
    private static final LocalTime SHOP_OPEN_TIME =
            LocalTime.of(8, 0);

    private static final LocalTime SHOP_CLOSE_TIME =
            LocalTime.of(22, 0);

    /*
     * If an hourly rental would return after 10:00 PM,
     * the bike cannot be returned while the shop is closed.
     *
     * Overnight rentals therefore have a minimum billable
     * duration of 12 hours, and the reservation remains active
     * until at least the next 08:00 AM opening time.
     */
    private static final int MIN_OVERNIGHT_HOURS = 12;

    private final BookingRepository bookingRepository;
    private final BikeRepository bikeRepository;
    private final UserAccountService userService;

    private final CouponRepository coupons;
    private final bikerental.admin.AdminLedger ledger;

    public BookingService(CouponRepository coupons, bikerental.admin.AdminLedger ledger,
            BookingRepository bookingRepository,
            BikeRepository bikeRepository,
            UserAccountService userService) {

        this.coupons = coupons;
        this.ledger = ledger;
        this.bookingRepository = bookingRepository;
        this.bikeRepository = bikeRepository;
        this.userService = userService;
    }

    // ---------------------------------------------------------
    // CREATE BOOKING
    // ---------------------------------------------------------

    @Transactional
    public Booking createBooking(
            Booking request,
            Long authenticatedUserId) {

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Booking data is required");
        }

        ledger.checkRider(authenticatedUserId);
        UserAccount user =
                userService.getRequiredUser(
                        authenticatedUserId);

        Bike bike =
                resolveBikeForBookingCreation(
                        request);

        /*
         * available=false now means the bike has been
         * manually/operationally disabled by admin.
         *
         * Normal scheduled bookings will later be handled
         * using time-slot conflict checks instead of
         * permanently disabling the bike.
         */
        if (!bike.isAvailable()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This bike is currently unavailable");
        }

        RentalWindow window =
                validateAndBuildWindow(request);

        /*
         * Check only bookings whose time range overlaps.
         */
        Booking conflictingBooking =
                findConflictingBooking(
                        bike,
                        window.start(),
                        window.end(),
                        null,
                        ACTIVE_STATUSES);

        if (conflictingBooking != null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This bike is already booked for the selected time");
        }

        double totalAmount;

        Double hourlyPrice =
                bike.getPricePerHour();

        if ("HOURLY".equals(window.rentalType())) {

            if (hourlyPrice == null
                    || !Double.isFinite(hourlyPrice)
                    || hourlyPrice <= 0) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Hourly rental price is not configured for this bike");
            }

            totalAmount =
                    hourlyPrice
                            * window.durationHours();

        } else {

            totalAmount =
                    bike.getPricePerDay()
                            * window.durationDays();
        }

        /*
         * Do NOT save the frontend request directly.
         *
         * Create a clean backend-owned booking so that
         * frontend cannot manipulate:
         *
         * userId
         * customerName
         * phone
         * bikeName
         * prices
         * totalAmount
         * status
         * start/end timestamps
         */
        Booking booking =
                new Booking();

        booking.setUserId(
                user.getId());

        booking.setCustomerName(
                user.getFullName());

        booking.setPhone(
                user.getPhone());

        booking.setBikeId(
                bike.getId());

        booking.setBikeName(
                bike.getName());

        booking.setDate(
                window.date().toString());

        booking.setRentalType(
                window.rentalType());

        booking.setPickupTime(
                window.pickupTime());

        booking.setDurationDays(
                window.durationDays());

        booking.setDurationHours(
                window.durationHours());

        booking.setPricePerDay(
                bike.getPricePerDay());

        booking.setPricePerHour(
                hourlyPrice);

        booking.deadline(deadline(window.start(),window.rentalType()));
        booking.prepareNotices();
        if (request.getCouponCode() != null && !request.getCouponCode().isBlank()) {
            Coupon deal = validCoupon(request.getCouponCode());
            double discount = roundMoney(totalAmount * deal.percentOff / 100.0);
            booking.setCouponCode(deal.code);
            booking.applyDiscount(discount);
            totalAmount -= discount;
        }
        booking.usePickupPayment();
        booking.setTotalAmount(
                roundMoney(totalAmount));

        booking.setStartDateTime(
                window.start());

        booking.setEndDateTime(
                window.end());

        booking.setStatus(
                "PENDING");

        /*
         * IMPORTANT:
         *
         * Do NOT call:
         *
         * bike.setAvailable(false)
         *
         * because one booking should only reserve its
         * own time interval.
         */

        return bookingRepository.save(
                booking);
    }

    // ---------------------------------------------------------
    // LIST BOOKINGS
    // ---------------------------------------------------------

    public List<Booking> getAllBookings() {
        return bookingRepository.findAll();
    }

    public List<Booking> getBookingsForUser(
            Long userId) {

        userService.getRequiredUser(
                userId);

        return bookingRepository
                .findByUserIdOrderByIdDesc(
                        userId);
    }

    // ---------------------------------------------------------
    // PUBLIC BIKE AVAILABILITY
    // ---------------------------------------------------------

    /**
     * Returns only occupancy information required by the customer
     * booking UI. No user name, phone, email, booking id or other
     * customer data is exposed.
     */
    public BikeAvailabilityResponse getBikeAvailability(
            Long bikeId,
            String dateText,
            Integer durationHours) {

        if (bikeId == null || bikeId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "bikeId must be a positive number");
        }

        Bike bike =
                bikeRepository
                        .findById(bikeId)
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.NOT_FOUND,
                                                "Bike not found"));

        LocalDate date;

        try {
            date = LocalDate.parse(dateText);
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "date must use YYYY-MM-DD format");
        }

        LocalDate today =
                LocalDate.now(RENTAL_ZONE);

        if (date.isBefore(today)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Availability date cannot be in the past");
        }

        int requestedHours =
                durationHours == null
                        ? 1
                        : durationHours;

        if (requestedHours < 1
                || requestedHours > 12) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "durationHours must be between 1 and 12");
        }

        List<Booking> candidates =
                getCandidateBookings(
                        bike,
                        ACTIVE_STATUSES);

        LocalDateTime dayStart =
                date.atStartOfDay();

        LocalDateTime dayEnd =
                date.plusDays(1)
                        .atStartOfDay();

        List<BikeAvailabilityResponse.BookedSlot> bookedSlots =
                new ArrayList<>();

        Set<Long> bookedSlotSeenIds =
                new HashSet<>();

        for (Booking existing : candidates) {

            if (existing.getId() != null
                    && !bookedSlotSeenIds.add(
                            existing.getId())) {
                continue;
            }

            RentalWindow existingWindow;

            try {
                existingWindow =
                        getStoredBookingWindow(
                                existing);
            } catch (ResponseStatusException ex) {
                /*
                 * A malformed active legacy booking is treated as an
                 * all-day block rather than exposing a risky slot.
                 */
                bookedSlots.add(
                        new BikeAvailabilityResponse.BookedSlot(
                                dayStart.toString(),
                                dayEnd.toString(),
                                false,
                                false,
                                true));
                continue;
            }

            if (!rangesOverlap(
                    dayStart,
                    dayEnd,
                    existingWindow.start(),
                    existingWindow.end())) {
                continue;
            }

            LocalDateTime clippedStart =
                    existingWindow.start()
                            .isBefore(dayStart)
                                    ? dayStart
                                    : existingWindow.start();

            LocalDateTime clippedEnd =
                    existingWindow.end()
                            .isAfter(dayEnd)
                                    ? dayEnd
                                    : existingWindow.end();

            boolean startsBeforeDate =
                    existingWindow.start()
                            .isBefore(dayStart);

            boolean endsAfterDate =
                    existingWindow.end()
                            .isAfter(dayEnd);

            boolean allDay =
                    clippedStart.equals(dayStart)
                            && clippedEnd.equals(dayEnd);

            bookedSlots.add(
                    new BikeAvailabilityResponse.BookedSlot(
                            clippedStart.toString(),
                            clippedEnd.toString(),
                            startsBeforeDate,
                            endsAfterDate,
                            allDay));
        }

        bookedSlots.sort(
                (left, right) ->
                        left.startDateTime()
                                .compareTo(
                                        right.startDateTime()));

        List<BikeAvailabilityResponse.PickupSlot> pickupSlots =
                new ArrayList<>();

        LocalDateTime now =
                LocalDateTime.now(RENTAL_ZONE);

        for (int hour =
                     SHOP_OPEN_TIME.getHour();
             hour <= SHOP_CLOSE_TIME.getHour();
             hour++) {

            LocalTime pickupTime =
                    LocalTime.of(hour, 0);

            RentalWindow requestedWindow =
                    calculateHourlyWindow(
                            date,
                            pickupTime,
                            requestedHours,
                            false);

            boolean available = true;
            String reason = "AVAILABLE";

            if (!bike.isAvailable()) {
                available = false;
                reason = "VEHICLE_UNAVAILABLE";

            } else if (!requestedWindow.start()
                    .isAfter(now)) {
                available = false;
                reason = "PAST";

            } else {
                Booking conflict =
                        findConflictingBookingInCandidates(
                                candidates,
                                requestedWindow.start(),
                                requestedWindow.end(),
                                null);

                if (conflict != null) {
                    available = false;
                    reason = "BOOKED";
                }
            }

            pickupSlots.add(
                    new BikeAvailabilityResponse.PickupSlot(
                            pickupTime.format(TIME_FORMAT),
                            available,
                            reason));
        }

        return new BikeAvailabilityResponse(
                bike.getId(),
                bike.getName(),
                date.toString(),
                bike.isAvailable(),
                requestedHours,
                SHOP_OPEN_TIME.format(TIME_FORMAT),
                SHOP_CLOSE_TIME.format(TIME_FORMAT),
                bookedSlots,
                pickupSlots);
    }

    /**
     * Returns whether a complete daily date range is available.
     * This is informational only; createBooking remains authoritative.
     */
    public DailyAvailabilityResponse getBikeDailyAvailability(
            Long bikeId,
            String dateText,
            Integer durationDays) {

        if (bikeId == null || bikeId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "bikeId must be a positive number");
        }

        Bike bike =
                bikeRepository
                        .findById(bikeId)
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.NOT_FOUND,
                                                "Bike not found"));

        LocalDate date;

        try {
            date = LocalDate.parse(dateText);
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "date must use YYYY-MM-DD format");
        }

        LocalDate today =
                LocalDate.now(RENTAL_ZONE);

        if (date.isBefore(today)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Availability date cannot be in the past");
        }

        RentalWindow window =
                buildDailyWindow(
                        durationDays,
                        date);

        boolean available =
                bike.isAvailable();

        String reason =
                available
                        ? "AVAILABLE"
                        : "VEHICLE_UNAVAILABLE";

        if (available) {

            Booking conflict =
                    findConflictingBooking(
                            bike,
                            window.start(),
                            window.end(),
                            null,
                            ACTIVE_STATUSES);

            if (conflict != null) {
                available = false;
                reason = "BOOKED";
            }
        }

        return new DailyAvailabilityResponse(
                bike.getId(),
                bike.getName(),
                window.date()
                        .toString(),
                window.end()
                        .toLocalDate()
                        .toString(),
                window.durationDays(),
                bike.isAvailable(),
                available,
                reason);
    }

    // ---------------------------------------------------------
    // GET BOOKING
    // ---------------------------------------------------------

    public Booking getBooking(Long id) {

        return bookingRepository
                .findById(id)
                .orElseThrow(
                        () ->
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Booking not found"));
    }

    public Booking getBookingForUser(
            Long id,
            Long userId) {

        Booking booking =
                getBooking(id);

        if (booking.getUserId() == null
                || !booking.getUserId()
                        .equals(userId)) {

            /*
             * Return 404 instead of 403 so another user
             * cannot confirm that the booking ID exists.
             */
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Booking not found");
        }

        return booking;
    }

    // ---------------------------------------------------------
    // APPROVE
    // ---------------------------------------------------------

    @Transactional
    public Booking approveBooking(
            Long id) {

        Booking booking = lockedBooking(id);
        if (expired(booking,LocalDateTime.now(RENTAL_ZONE)) || !"PENDING".equals(booking.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Only a current pending booking can be approved");
        }

        Bike bike =
                resolveBike(booking);

        if (booking.getBikeId() == null) {

            booking.setBikeId(
                    bike.getId());
        }

        RentalWindow window =
                getStoredBookingWindow(
                        booking);

        Booking conflict =
                findConflictingBooking(
                        bike,
                        window.start(),
                        window.end(),
                        booking.getId(),
                        Set.of("APPROVED"));

        if (conflict != null) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bike is already assigned to another booking during this time");
        }

        if (Boolean.TRUE.equals(bike.getMaintenance()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Vehicle under maintenance");
        booking.queueConfirmation();
        booking.setStatus(
                "APPROVED");

        return bookingRepository.save(
                booking);
    }

    // ---------------------------------------------------------
    // REJECT
    // ---------------------------------------------------------

    @Transactional
    public Booking rejectBooking(
            Long id) {

        Booking booking = lockedBooking(id);

        if (expired(booking,LocalDateTime.now(RENTAL_ZONE)) || !"PENDING".equals(
                booking.getStatus())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only a pending booking can be rejected");
        }

        booking.setStatus(
                "REJECTED");

        /*
         * We intentionally do not change bike.available.
         *
         * Rejecting one time slot must not affect
         * another booking slot.
         */

        return bookingRepository.save(
                booking);
    }

    // ---------------------------------------------------------
    // CLEAR
    // ---------------------------------------------------------

    @Transactional
    public void clearAllBookings() {

        /*
         * Booking deletion no longer modifies
         * bike availability.
         */
        if (bookingRepository.findAll().stream().anyMatch(b -> b.getPickedUpAt()!=null && (b.getReturnedAt()==null || (b.getDepositRupees()!=null && b.getDepositRupees()>0 && b.getDepositRefundedAt()==null)))) throw conflict("Return outstanding vehicles and deposits first");
        bookingRepository.deleteAll();
    }

    // ---------------------------------------------------------
    // BIKE RESOLUTION
    // ---------------------------------------------------------

    private Bike resolveBike(
            Booking request) {

        if (request.getBikeId() != null) {

            return bikeRepository
                    .findById(
                            request.getBikeId())
                    .orElseThrow(
                            () ->
                                    new ResponseStatusException(
                                            HttpStatus.NOT_FOUND,
                                            "Bike not found"));
        }

        /*
         * Compatibility with old/legacy records.
         * Only safe when the display name maps to exactly one bike.
         */
        if (request.getBikeName() != null
                && !request.getBikeName()
                        .isBlank()) {

            return resolveUniqueBikeByLegacyName(
                    request.getBikeName());
        }

        throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "bikeId is required");
    }

    private Bike resolveBikeForBookingCreation(
            Booking request) {

        if (request.getBikeId() == null
                || request.getBikeId() <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "bikeId must be a positive number");
        }

        return lockBikeById(
                request.getBikeId());
    }

    private Bike lockBikeById(
            Long bikeId) {

        return bikeRepository
                .findByIdForUpdate(
                        bikeId)
                .orElseThrow(
                        () ->
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Bike not found"));
    }

    private Bike resolveUniqueBikeByLegacyName(
            String bikeName) {

        List<Bike> matches =
                bikeRepository
                        .findByNameIgnoreCase(
                                bikeName.trim());

        if (matches.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Bike not found");
        }

        if (matches.size() > 1) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Legacy booking bike name is ambiguous");
        }

        return matches.get(0);
    }

    // ---------------------------------------------------------
    // NEW REQUEST VALIDATION
    // ---------------------------------------------------------

    private RentalWindow validateAndBuildWindow(
            Booking request) {

        if (request.getBikeId() == null
                || request.getBikeId() <= 0) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "bikeId must be a positive number");
        }

        if (request.getDate() == null
                || request.getDate()
                        .isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Pickup date is required");
        }

        LocalDate date;

        try {

            date =
                    LocalDate.parse(
                            request.getDate());

        } catch (DateTimeParseException ex) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Pickup date must use YYYY-MM-DD format");
        }

        LocalDate today =
                LocalDate.now(
                        RENTAL_ZONE);

        if (date.isBefore(today)) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Pickup date cannot be in the past");
        }

        /*
         * Old frontend compatibility:
         *
         * If rentalType is missing,
         * treat it as DAILY.
         */
        String rentalType =
                normalizeRentalType(
                        request.getRentalType());

        if ("HOURLY".equals(
                rentalType)) {

            return buildHourlyWindow(
                    request,
                    date);
        }

        return buildDailyWindow(
                request,
                date);
    }

    // ---------------------------------------------------------
    // HOURLY
    // ---------------------------------------------------------

    private RentalWindow buildHourlyWindow(
            Booking request,
            LocalDate date) {

        if (request.getPickupTime() == null
                || request.getPickupTime()
                        .isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Pickup time is required for hourly rental");
        }

        LocalTime pickupTime;

        try {

            pickupTime =
                    LocalTime.parse(
                            request.getPickupTime()
                                    .trim(),
                            TIME_FORMAT);

        } catch (DateTimeParseException ex) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Pickup time must use HH:mm format");
        }

        /*
         * Shop hours and pickup slots are the same:
         *
         * 08:00 AM through 10:00 PM.
         *
         * Pickup slots are exactly one hour apart, so minutes
         * must always be 00.
         */
        if (pickupTime.isBefore(SHOP_OPEN_TIME)
                || pickupTime.isAfter(SHOP_CLOSE_TIME)) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Pickup time must be between 08:00 and 22:00");
        }

        if (pickupTime.getMinute() != 0
                || pickupTime.getSecond() != 0
                || pickupTime.getNano() != 0) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Pickup time must use a one-hour slot");
        }

        Integer requestedHours =
                request.getDurationHours();

        if (requestedHours == null
                || requestedHours < 1
                || requestedHours > 12) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Hourly duration must be between 1 and 12 hours");
        }

        return calculateHourlyWindow(
                date,
                pickupTime,
                requestedHours,
                true);
    }

    private RentalWindow calculateHourlyWindow(
            LocalDate date,
            LocalTime pickupTime,
            int requestedHours,
            boolean enforceFuture) {

        LocalDateTime start =
                LocalDateTime.of(
                        date,
                        pickupTime);

        if (enforceFuture) {
            LocalDateTime now =
                    LocalDateTime.now(
                            RENTAL_ZONE);

            if (!start.isAfter(now)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Hourly pickup time must be in the future");
            }
        }

        LocalDateTime requestedEnd =
                start.plusHours(
                        requestedHours);

        LocalDateTime sameDayClosing =
                LocalDateTime.of(
                        date,
                        SHOP_CLOSE_TIME);

        LocalDateTime finalEnd =
                requestedEnd;

        int billableHours =
                requestedHours;

        /*
         * If the requested return crosses 10:00 PM, keep the bike
         * until at least the next 08:00 AM opening and enforce the
         * existing 12-hour overnight minimum. This is the same rule
         * used for both the real booking and availability preview.
         */
        if (requestedEnd.isAfter(
                sameDayClosing)) {

            LocalDateTime nextOpening =
                    date.plusDays(1)
                            .atTime(
                                    SHOP_OPEN_TIME);

            LocalDateTime minimumOvernightEnd =
                    start.plusHours(
                            MIN_OVERNIGHT_HOURS);

            finalEnd =
                    latestOf(
                            requestedEnd,
                            nextOpening,
                            minimumOvernightEnd);

            long calculatedHours =
                    Duration.between(
                            start,
                            finalEnd)
                            .toHours();

            if (calculatedHours < 1
                    || calculatedHours > Integer.MAX_VALUE) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Unable to calculate hourly rental duration");
            }

            billableHours =
                    (int) calculatedHours;
        }

        return new RentalWindow(
                "HOURLY",
                date,
                pickupTime.format(
                        TIME_FORMAT),
                null,
                billableHours,
                start,
                finalEnd);
    }

    // ---------------------------------------------------------
    // DAILY
    // ---------------------------------------------------------

    private RentalWindow buildDailyWindow(
            Booking request,
            LocalDate date) {

        return buildDailyWindow(
                request.getDurationDays(),
                date);
    }

    private RentalWindow buildDailyWindow(
            Integer days,
            LocalDate date) {

        if (days == null
                || days < 1
                || days > 30) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Daily duration must be between 1 and 30 days");
        }

        /*
         * A daily booking occupies the whole date range.
         *
         * Example:
         *
         * 15 Aug, 2 days
         *
         * start = 15 Aug 00:00
         * end   = 17 Aug 00:00
         */
        LocalDateTime start =
                date.atStartOfDay();

        LocalDateTime end =
                start.plusDays(days);

        return new RentalWindow(
                "DAILY",
                date,
                null,
                days,
                null,
                start,
                end);
    }

    // ---------------------------------------------------------
    // OVERLAP CHECKING
    // ---------------------------------------------------------

    private Booking findConflictingBooking(
            Bike bike,
            LocalDateTime requestedStart,
            LocalDateTime requestedEnd,
            Long excludeBookingId,
            Set<String> statuses) {

        return findConflictingBookingInCandidates(
                getCandidateBookings(
                        bike,
                        statuses),
                requestedStart,
                requestedEnd,
                excludeBookingId);
    }

    private List<Booking> getCandidateBookings(
            Bike bike,
            Set<String> statuses) {

        List<Booking> candidates =
                new ArrayList<>();

        /*
         * Normal modern records.
         */
        candidates.addAll(
                bookingRepository
                        .findByBikeIdAndStatusIn(
                                bike.getId(),
                                statuses));

        /*
         * Compatibility for old bookings that may only contain
         * bikeName. Scope this to bikeId IS NULL so modern bookings
         * for another bike with the same display name do not collide.
         */
        candidates.addAll(
                bookingRepository
                        .findByBikeIdIsNullAndBikeNameIgnoreCaseAndStatusIn(
                                bike.getName(),
                                statuses));

        LocalDateTime now=LocalDateTime.now(RENTAL_ZONE);
        candidates.removeIf(b -> expired(b,now));
        return candidates;
    }

    private Booking findConflictingBookingInCandidates(
            List<Booking> candidates,
            LocalDateTime requestedStart,
            LocalDateTime requestedEnd,
            Long excludeBookingId) {

        Set<Long> seenIds =
                new HashSet<>();

        for (Booking existing : candidates) {

            if (existing.getId() != null) {

                if (!seenIds.add(
                        existing.getId())) {
                    continue;
                }
            }

            if (excludeBookingId != null
                    && excludeBookingId.equals(
                            existing.getId())) {
                continue;
            }

            RentalWindow existingWindow;

            try {
                existingWindow =
                        getStoredBookingWindow(
                                existing);
            } catch (ResponseStatusException ex) {
                /*
                 * If an active legacy booking is too damaged to
                 * calculate safely, block the requested slot rather
                 * than risk double-booking the same bike.
                 */
                return existing;
            }

            if (rangesOverlap(
                    requestedStart,
                    requestedEnd,
                    existingWindow.start(),
                    existingWindow.end())) {
                return existing;
            }
        }

        return null;
    }

    private boolean rangesOverlap(
            LocalDateTime startA,
            LocalDateTime endA,
            LocalDateTime startB,
            LocalDateTime endB) {

        /*
         * Intervals are treated as:
         *
         * [start, end)
         *
         * Therefore:
         *
         * Booking A: 10:00 - 12:00
         * Booking B: 12:00 - 14:00
         *
         * does NOT conflict.
         */
        return startA.isBefore(endB)
                && endA.isAfter(startB);
    }

    // ---------------------------------------------------------
    // EXISTING / LEGACY BOOKING WINDOW
    // ---------------------------------------------------------

    private RentalWindow getStoredBookingWindow(
            Booking booking) {

        /*
         * New bookings already store exact
         * backend-generated timestamps.
         */
        if (booking.getStartDateTime() != null
                && booking.getEndDateTime() != null) {

            return new RentalWindow(
                    normalizeRentalType(
                            booking.getRentalType()),
                    booking.getStartDateTime()
                            .toLocalDate(),
                    booking.getPickupTime(),
                    booking.getDurationDays(),
                    booking.getDurationHours(),
                    booking.getPickedUpAt()!=null && booking.getPickedUpAt().isBefore(booking.getStartDateTime())
                            ? booking.getPickedUpAt() : booking.getStartDateTime(),
                    booking.getEndDateTime());
        }

        /*
         * Legacy booking fallback.
         */
        if (booking.getDate() == null
                || booking.getDate()
                        .isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Existing booking does not contain a valid rental date");
        }

        LocalDate date;

        try {

            date =
                    LocalDate.parse(
                            booking.getDate());

        } catch (DateTimeParseException ex) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Existing booking contains an invalid rental date");
        }

        String rentalType =
                normalizeRentalType(
                        booking.getRentalType());

        if ("HOURLY".equals(
                rentalType)) {

            if (booking.getPickupTime() == null
                    || booking.getDurationHours() == null) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Existing hourly booking is incomplete");
            }

            LocalTime time;

            try {

                time =
                        LocalTime.parse(
                                booking.getPickupTime(),
                                TIME_FORMAT);

            } catch (DateTimeParseException ex) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Existing hourly booking contains invalid pickup time");
            }

            LocalDateTime start =
                    LocalDateTime.of(
                            date,
                            time);

            LocalDateTime end =
                    start.plusHours(
                            booking.getDurationHours());

            return new RentalWindow(
                    "HOURLY",
                    date,
                    time.format(
                            TIME_FORMAT),
                    null,
                    booking.getDurationHours(),
                    start,
                    end);
        }

        /*
         * Old bookings had only:
         *
         * date + durationDays
         *
         * so treat them as DAILY.
         */
        int days =
                booking.getDurationDays() == null
                        || booking.getDurationDays() < 1
                                ? 1
                                : booking.getDurationDays();

        LocalDateTime start =
                date.atStartOfDay();

        LocalDateTime end =
                start.plusDays(days);

        return new RentalWindow(
                "DAILY",
                date,
                null,
                days,
                null,
                start,
                end);
    }

    // ---------------------------------------------------------
    // HELPERS
    // ---------------------------------------------------------

    private String normalizeRentalType(
            String rentalType) {

        /*
         * Compatibility with the currently deployed
         * frontend before hourly UI is added.
         */
        if (rentalType == null
                || rentalType.isBlank()) {

            return "DAILY";
        }

        String normalized =
                rentalType
                        .trim()
                        .toUpperCase(
                                Locale.ROOT);

        if (!"DAILY".equals(normalized)
                && !"HOURLY".equals(normalized)) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "rentalType must be DAILY or HOURLY");
        }

        return normalized;
    }

    private LocalDateTime latestOf(
            LocalDateTime first,
            LocalDateTime second,
            LocalDateTime third) {

        LocalDateTime latest =
                first.isAfter(second)
                        ? first
                        : second;

        return latest.isAfter(third)
                ? latest
                : third;
    }

    private double roundMoney(
            double value) {

        return Math.round(
                value * 100.0)
                / 100.0;
    }

    /*
     * Internal backend representation.
     */
    private record RentalWindow(
            String rentalType,
            LocalDate date,
            String pickupTime,
            Integer durationDays,
            Integer durationHours,
            LocalDateTime start,
            LocalDateTime end) {
    }

    private Booking lockedBooking(Long id) {
        Booking b=bookingRepository.findLockedById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found"));
        return b;
    }

    @Transactional
    public Booking cancelBooking(Long id, Long userId,String reason) {
        Booking booking = lockedBooking(id);
        if (!userId.equals(booking.getUserId()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found");
        if (expired(booking,LocalDateTime.now(RENTAL_ZONE)) || !"PENDING".equals(booking.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending requests can be cancelled");
        if(reason!=null && reason.length()>240) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        booking.cancelWithReason(reason);
        return bookingRepository.save(booking);
    }

    @Transactional
    public Booking recordPickupPayment(Long id) {
        Booking booking = lockedBooking(id);
        if (!"APPROVED".equals(booking.getStatus()) || !Boolean.TRUE.equals(booking.getPayAtPickup())
                || booking.getPaidAt() != null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment cannot be recorded for this booking");
        booking.markPaid();
        return bookingRepository.save(booking);
    }

    public record Review(Long bikeId, int rating, String comment) {}

    private Review publicReview(Booking b) {
        return new Review(b.getBikeId(), b.getRideRating(), b.getRideComment());
    }

    public List<Review> reviews() {
        return bookingRepository.findByRideRatingIsNotNullOrderByIdDesc()
                .stream().map(this::publicReview).toList();
    }

    @Transactional
    public Review review(Long id, Long owner, Integer rating, String comment) {
        Booking b = lockedBooking(id);
        if (!owner.equals(b.getUserId()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found");
        boolean finished = "COMPLETED".equals(b.getStatus()) ||
                ("APPROVED".equals(b.getStatus()) && b.getPaidAt() != null && b.getPickedUpAt()==null &&
                 b.getEndDateTime() != null && !b.getEndDateTime().isAfter(LocalDateTime.now(RENTAL_ZONE)));
        if (!finished || b.getBikeId() == null || b.getRideRating() != null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ride unavailable for review");
        String text = comment == null ? "" : comment.strip();
        if (rating == null || rating < 1 || rating > 5 || text.length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid review");
        b.recordReview(rating, text);
        return publicReview(bookingRepository.save(b));
    }

    public Coupon validCoupon(String code) {
        return coupons.findById(code.trim().toUpperCase(Locale.ROOT))
                .filter(c -> c.valid(LocalDate.now(RENTAL_ZONE)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired coupon"));
    }

    @Transactional
    public Bike maintenance(Long id, boolean enabled) {
        Bike bike = bikeRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (enabled) {
            var reservations = new ArrayList<>(bookingRepository.findByBikeIdAndStatusIn(id, ACTIVE_STATUSES));
            reservations.addAll(bookingRepository.findByBikeIdIsNullAndBikeNameIgnoreCaseAndStatusIn(bike.getName(),ACTIVE_STATUSES));
            reservations.removeIf(b -> expired(b,LocalDateTime.now(RENTAL_ZONE)));
            if (bookingRepository.existsByBikeIdAndPickedUpAtIsNotNullAndReturnedAtIsNull(id) || reservations.stream().anyMatch(b -> b.getEndDateTime()==null ||
                    b.getEndDateTime().isAfter(LocalDateTime.now(RENTAL_ZONE))))
                throw new ResponseStatusException(HttpStatus.CONFLICT,"Resolve active reservations first");
        }
        if (Boolean.TRUE.equals(bike.getMaintenance())!=enabled) ledger.maintenance(bike,enabled);
        bike.setMaintenance(enabled);
        return bikeRepository.save(bike);
    }

    @org.springframework.beans.factory.annotation.Value("${app.pending.expiry:true}")
    private boolean expiryEnabled;

    private LocalDateTime deadline(LocalDateTime start,String rentalType) {
        if (!expiryEnabled) return null;
        LocalDateTime end="HOURLY".equals(rentalType)?start:start.toLocalDate().atTime(SHOP_CLOSE_TIME);
        if (!end.isAfter(LocalDateTime.now(RENTAL_ZONE))) throw conflict("Pickup window closed");
        return end;
    }

    private boolean expired(Booking b,LocalDateTime now) {
        return "PENDING".equals(b.getStatus()) && b.getPendingUntil()!=null && !b.getPendingUntil().isAfter(now);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=60000)
    public void expireRequests() { bookingRepository.expirePending(LocalDateTime.now(RENTAL_ZONE)); }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT,message);
    }

    public record CalendarDay(LocalDate date,String state) {}

    @Transactional(readOnly=true)
    public List<CalendarDay> calendar(Long bikeId) {
        Bike bike=bikeRepository.findById(bikeId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        var candidates=getCandidateBookings(bike,ACTIVE_STATUSES);
        var days=new ArrayList<CalendarDay>();
        LocalDate today=LocalDate.now(RENTAL_ZONE);
        for(int offset=0;offset<=90;offset++) {
            var date=today.plusDays(offset);
            var start=date.atStartOfDay();
            boolean blocked=!bike.isAvailable() || Boolean.TRUE.equals(bike.getMaintenance());
            boolean reserved=findConflictingBookingInCandidates(candidates,start,start.plusDays(1),null)!=null;
            blocked |= offset==0 && !LocalTime.now(RENTAL_ZONE).isBefore(SHOP_CLOSE_TIME);
            String state=blocked?"Unavailable":!reserved?"Open":"Booked";
            if(!blocked && reserved && bike.getPricePerHour()!=null && bike.getPricePerHour()>0) {
                for(int h=8;h<=22;h++) {
                    var slot=calculateHourlyWindow(date,LocalTime.of(h,0),1,false);
                    if(slot.start().isAfter(LocalDateTime.now(RENTAL_ZONE)) &&
                       findConflictingBookingInCandidates(candidates,slot.start(),slot.end(),null)==null) {
                        state="Hours only"; break;
                    }
                }
            }
            days.add(new CalendarDay(date,state));
        }
        return days;
    }

    @Transactional
    public Booking reschedule(Long id,Long owner,LocalDate date,String previousDate) {
        Booking b=lockedBooking(id);
        if(!owner.equals(b.getUserId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var now=LocalDateTime.now(RENTAL_ZONE);
        if(!"PENDING".equals(b.getStatus()) || expired(b,now) || !java.util.Objects.equals(b.getDate(),previousDate))
            throw conflict("Refresh the booking and try again");
        if(date==null || date.isBefore(now.toLocalDate()) || date.isAfter(now.toLocalDate().plusDays(90)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a date within 90 days");
        if(b.getBikeId()==null) throw conflict("Missing vehicle");
        ledger.checkRider(owner);
        Bike bike=lockBikeById(b.getBikeId());
        if(!bike.isAvailable() || Boolean.TRUE.equals(bike.getMaintenance())) throw conflict("Unavailable");
        RentalWindow old=getStoredBookingWindow(b);
        // Preserve the original billed window, including overnight extensions.
        long shift=java.time.temporal.ChronoUnit.DAYS.between(old.start().toLocalDate(),date);
        var start=old.start().plusDays(shift);
        var end=old.end().plusDays(shift);
        if(shift==0 || ("HOURLY".equals(old.rentalType()) && !start.isAfter(now)) ||
            findConflictingBooking(bike,start,end,id,ACTIVE_STATUSES)!=null) throw conflict("Choose another date");
        b.setDate(date.toString());
        b.setStartDateTime(start);
        b.setEndDateTime(end);
        b.deadline(deadline(start,old.rentalType()));
        return bookingRepository.save(b);
    }

    private int amount(Integer value) {
        if(value==null || value<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter whole rupees");
        return value;
    }

    @Transactional
    public String issuePass(Long id, Long owner, String agreement, String phone) {
        Booking b=lockedBooking(id);
        if(owner==null || !owner.equals(b.getUserId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var now=LocalDateTime.now(RENTAL_ZONE);
        if(!"APPROVED".equals(b.getStatus()) || b.getPickedUpAt()!=null ||
            !now.isBefore(getStoredBookingWindow(b).end())) throw conflict("Pickup unavailable");
        if(!"v1".equals(agreement) || (phone!=null && !phone.matches("[6-9][0-9]{9}")))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        byte[] bytes=new byte[12];
        new java.security.SecureRandom().nextBytes(bytes);
        String code=java.util.HexFormat.of().withUpperCase().formatHex(bytes);
        b.issuePass(digest(code),now,phone);
        return code;
    }

    private static String digest(String code){
        try{
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(code.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        }catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }

    @org.springframework.transaction.annotation.Transactional
    public String emergency(Long id){
        Booking b=lockedBooking(id);
        return b.getPickedUpAt()!=null && b.getReturnedAt()==null ? b.emergency():null;
    }

    @org.springframework.transaction.annotation.Transactional
    public Booking pickup(Long id,Integer deposit, String code, boolean checked) {
        Booking b=lockedBooking(id);
        if(b.getPickedUpAt()!=null) throw conflict("Pickup already recorded. Refresh bookings.");
        if(!"APPROVED".equals(b.getStatus())) throw conflict("Approve this booking first.");
        if(b.getPaidAt()==null) throw conflict("Record rental payment before pickup.");
        if(b.getBikeId()==null) throw conflict("This booking has no linked vehicle.");
        Bike bike=lockBikeById(b.getBikeId());
        var now=LocalDateTime.now(RENTAL_ZONE);
        var window=getStoredBookingWindow(b);
        var opens=window.start().minusMinutes(30);
        if(now.isBefore(opens)) throw conflict("Pickup opens at "+opens.toString().replace('T',' ')+" IST.");
        if(!now.isBefore(window.end())) throw conflict("Pickup window closed. The scheduled return time has passed.");
        if(Boolean.TRUE.equals(bike.getMaintenance())) throw conflict("Finish vehicle maintenance before pickup.");
        if(!bike.isAvailable()) throw conflict("This vehicle is marked unavailable.");
        if(bookingRepository.existsByBikeIdAndPickedUpAtIsNotNullAndReturnedAtIsNull(b.getBikeId()))
            throw conflict("Record the previous rider's return before pickup.");
        if(now.isBefore(window.start()) && findConflictingBooking(bike,now,window.start(),id,ACTIVE_STATUSES)!=null)
            throw conflict("Another reservation overlaps early pickup. Wait until that reservation ends.");
        if(b.getAgreementAt()!=null){
            if(!checked) throw conflict("Check the rider's original driving licence.");
            if(code==null || !code.matches("[A-F0-9]{24}") || !b.accepts(digest(code),now))
                throw conflict("Invalid or expired pass. Ask the rider for a new code.");
            b.verified(now);
        }
        b.handOver(now,amount(deposit));
        return bookingRepository.save(b);
    }

    @Transactional
    public Booking finish(Long id,Integer fee) {
        Booking b=lockedBooking(id);
        if(!"APPROVED".equals(b.getStatus()) || b.getPickedUpAt()==null || b.getReturnedAt()!=null)
            throw conflict("Record pickup first");
        var now=LocalDateTime.now(RENTAL_ZONE);
        if(amount(fee)>0 && !now.isAfter(getStoredBookingWindow(b).end())) throw conflict("Return is not late");
        if("PENDING".equals(b.getExtensionStatus())) b.decide(false,null);
        b.finish(now,fee);
        return bookingRepository.save(b);
    }

    @Transactional
    public Booking refund(Long id) {
        Booking b=lockedBooking(id);
        if(b.getReturnedAt()==null || b.getDepositRefundedAt()!=null || b.getDepositRupees()==null || b.getDepositRupees()<=0)
            throw conflict("No outstanding deposit");
        b.refundDeposit(LocalDateTime.now(RENTAL_ZONE));
        return bookingRepository.save(b);
    }


    @Transactional
    public Booking extend(Long id,Long owner,Integer hours,Boolean approve,Integer quote){
        Booking b=lockedBooking(id);
        boolean request=owner!=null;
        if(request){
            if(!owner.equals(b.getUserId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            if(hours==null || hours<1 || hours>24) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            if(b.getExtensionStatus()!=null) throw conflict("Already requested");
        }else{
            if(!"PENDING".equals(b.getExtensionStatus()) || approve==null) throw conflict("No pending request");
            if(!approve){b.decide(false,null);return bookingRepository.save(b);}
            amount(quote);
            hours=b.getExtensionHours();
        }
        if(!"APPROVED".equals(b.getStatus()) || b.getPickedUpAt()==null || b.getReturnedAt()!=null ||
            b.getBikeId()==null || b.getEndDateTime()==null || b.getPaidAt()==null)
            throw conflict("Only a paid active ride can be extended.");
        ledger.checkRider(b.getUserId());
        Bike bike=lockBikeById(b.getBikeId());
        var end=b.getEndDateTime();
        if(!end.isAfter(LocalDateTime.now(RENTAL_ZONE))) throw conflict("Return deadline passed.");
        if(!bike.isAvailable() || Boolean.TRUE.equals(bike.getMaintenance()) ||
           findConflictingBooking(bike,end,end.plusHours(hours),id,ACTIVE_STATUSES)!=null)
            throw conflict("Vehicle unavailable for the extra hours.");
        if(request)b.ask(hours); else b.decide(true,quote);
        return bookingRepository.save(b);
    }


    // Share these windows across the fleet. The booking write still checks under lock.
    @Transactional(readOnly=true)
    public List<Long> fleetAvailability(LocalDate date,boolean daily,int duration) {
        var now=LocalDateTime.now(RENTAL_ZONE);
        var today=now.toLocalDate();
        if(date.isBefore(today)||date.isAfter(today.plusDays(90))||duration<1||duration>(daily?30:12))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var windows=new ArrayList<RentalWindow>();
        if(daily) windows.add(buildDailyWindow(duration,date));
        else for(int h=SHOP_OPEN_TIME.getHour();h<=SHOP_CLOSE_TIME.getHour();h++) {
            var slot=calculateHourlyWindow(date,LocalTime.of(h,0),duration,false);
            if(slot.start().isAfter(now)) windows.add(slot);
        }
        if(windows.isEmpty()) return List.of();
        var byId=new java.util.HashMap<Long,List<Booking>>();
        var legacy=new java.util.TreeMap<String,List<Booking>>(String.CASE_INSENSITIVE_ORDER);
        for(var b:bookingRepository.findByStatusIn(ACTIVE_STATUSES)){
            if(expired(b,now)) continue;
            if(b.getBikeId()!=null) byId.computeIfAbsent(b.getBikeId(),k->new ArrayList<>()).add(b);
            else if(b.getBikeName()!=null) legacy.computeIfAbsent(b.getBikeName(),k->new ArrayList<>()).add(b);
        }
        var ids=new ArrayList<Long>();
        for(var bike:bikeRepository.operationalFleet()){
            var candidates=new ArrayList<>(byId.getOrDefault(bike.getId(),List.of()));
            if(bike.getName()!=null)candidates.addAll(legacy.getOrDefault(bike.getName(),List.of()));
            if(windows.stream().anyMatch(w->findConflictingBookingInCandidates(candidates,w.start(),w.end(),null)==null))
                ids.add(bike.getId());
        }
        return ids;
    }

}
