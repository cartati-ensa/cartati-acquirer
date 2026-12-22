package com.bankati.user.repository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.bankati.user.domain.Role;
import com.bankati.user.domain.User;
import com.bankati.user.domain.UserStatus;

import jakarta.persistence.LockModeType;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByPhoneNumber(String phoneNumber);

    /**
     * CFL-19 : lecture verrouillée pour la connexion. Sans verrou, des essais simultanés lisent le même
     * compteur : un seul est compté, et le blocage après 5 échecs se contourne.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.phoneNumber = :phoneNumber")
    Optional<User> findByPhoneNumberForUpdate(@Param("phoneNumber") String phoneNumber);

    /** {@code pattern} : en minuscules, avec ses « % ». Porte sur « prénom nom », « nom prénom » et le téléphone. */
    @Query("""
            select u from User u
            where u.role in :roles and u.status in :statuses
              and (lower(concat(u.firstName, ' ', u.lastName)) like :pattern
                or lower(concat(u.lastName, ' ', u.firstName)) like :pattern
                or u.phoneNumber like :pattern)
            """)
    Page<User> search(@Param("pattern") String pattern, @Param("roles") Collection<Role> roles,
                      @Param("statuses") Collection<UserStatus> statuses, Pageable pageable);

    boolean existsByPhoneNumber(String phoneNumber);

    boolean existsByNationalId(String nationalId);

    boolean existsByRole(Role role);
}
