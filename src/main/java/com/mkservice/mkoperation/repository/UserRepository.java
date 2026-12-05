package com.mkservice.mkoperation.repository;

import com.mkservice.mkoperation.domain.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    @Query("select u from User u where u.role <> :managementRole or u.username not in :technicalUsernames")
    org.springframework.data.domain.Page<User> findTeamDirectory(
            @Param("managementRole") com.mkservice.mkoperation.domain.Role managementRole,
            @Param("technicalUsernames") java.util.Set<String> technicalUsernames,
            org.springframework.data.domain.Pageable pageable);

    @Query("select u from User u where u.role = :managementRole and u.username in :technicalUsernames")
    org.springframework.data.domain.Page<User> findTechnicalDirectory(
            @Param("managementRole") com.mkservice.mkoperation.domain.Role managementRole,
            @Param("technicalUsernames") java.util.Set<String> technicalUsernames,
            org.springframework.data.domain.Pageable pageable);

    // One transaction-wide lock serializes the count and status change across all administrators.
    @Query(value="SELECT true FROM pg_advisory_xact_lock(8473372402)",nativeQuery=true)
    boolean lockAccessChanges();

    long countByRoleAndActiveTrueAndActivationPendingFalse(com.mkservice.mkoperation.domain.Role role);

    org.springframework.data.domain.Page<User> findByRole(com.mkservice.mkoperation.domain.Role role, org.springframework.data.domain.Pageable pageable);

    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByEmailIgnoreCase(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findLockedById(@Param("id") UUID id);
}
