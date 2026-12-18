package bikerental.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import bikerental.model.Booking;

public interface BookingRepository
        extends JpaRepository<Booking, Long> {

    boolean existsByBikeIdAndStatusIn(
            Long bikeId,
            Collection<String> statuses);

    boolean existsByBikeIdIsNullAndBikeNameIgnoreCaseAndStatusIn(
            String bikeName,
            Collection<String> statuses);

    List<Booking> findByBikeIdAndStatusIn(
            Long bikeId,
            Collection<String> statuses);

    List<Booking> findByBikeIdIsNullAndBikeNameIgnoreCaseAndStatusIn(
            String bikeName,
            Collection<String> statuses);

    Optional<Booking> findFirstByBikeIdAndStatusOrderByIdDesc(
            Long bikeId,
            String status);

    List<Booking> findByUserIdOrderByIdDesc(
            Long userId);

    long countByUserId(Long userId);

    @org.springframework.data.jpa.repository.Query(value = "SELECT * FROM booking WHERE id = ?1 FOR UPDATE", nativeQuery = true)
    Optional<Booking> findLockedById(Long id);

    List<Booking> findByRideRatingIsNotNullOrderByIdDesc();

    @org.springframework.data.jpa.repository.Query("""
        select b from Booking b where b.status='APPROVED' and b.startDateTime > ?1
        and (b.noticeStage='CONFIRM' or (b.noticeStage='REMIND' and b.startDateTime <= ?2))
        order by b.startDateTime
        """)
    List<Booking> dueNotices(java.time.LocalDateTime now, java.time.LocalDateTime soon,
                             org.springframework.data.domain.Pageable page);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("""
        update Booking b set b.noticeStage=?3 where b.id=?1 and b.noticeStage=?2 and b.status='APPROVED'
        """)
    int moveNotice(Long id, String expected, String next);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update Booking b set b.status='EXPIRED' where b.status='PENDING' and b.pendingUntil<=?1")
    int expirePending(java.time.LocalDateTime now);

    boolean existsByBikeIdAndPickedUpAtIsNotNullAndReturnedAtIsNull(Long bikeId);


    List<Booking> findByStatusIn(Collection<String> statuses);

}
