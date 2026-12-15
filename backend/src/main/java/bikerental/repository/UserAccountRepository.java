package bikerental.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import bikerental.model.UserAccount;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {
    Optional<UserAccount> findByEmailIgnoreCase(String email);
    Optional<UserAccount> findByPhone(String phone);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByPhone(String phone);
    List<UserAccount> findAllByOrderByCreatedAtDesc();

    @org.springframework.data.jpa.repository.Query(value = "SELECT * FROM users WHERE LOWER(email) = LOWER(?1) FOR UPDATE", nativeQuery = true)
    Optional<UserAccount> findLockedByEmailIgnoreCase(String email);

    @org.springframework.data.jpa.repository.Query(
        "select coalesce(u.sessionVersion, 0) from UserAccount u where u.id = ?1 and u.active = true and u.emailVerified = true")
    Optional<Long> activeSessionVersion(Long id);
}
