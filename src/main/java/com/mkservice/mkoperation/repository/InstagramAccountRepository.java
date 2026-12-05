package com.mkservice.mkoperation.repository;

import com.mkservice.mkoperation.domain.InstagramAccount;
import com.mkservice.mkoperation.domain.InstagramAccountType;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InstagramAccountRepository extends JpaRepository<InstagramAccount, UUID> {
    boolean existsByUsername(String username);
    boolean existsByType(InstagramAccountType type);
    boolean existsByUsernameAndIdNot(String username, UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from InstagramAccount account where account.id = :id")
    Optional<InstagramAccount> findLockedById(@Param("id") UUID id);

    @Query("""
            select account from InstagramAccount account
            where account.course.active = true
              and exists (select link.id from UserCourse link
                          where link.user.id = :userId and link.course.id = account.course.id)
            """)
    Page<InstagramAccount> findVisibleToCoordinator(@Param("userId") UUID userId, Pageable pageable);
}
