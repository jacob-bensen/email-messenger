package com.emailmessenger.repository;

import com.emailmessenger.domain.PushSubscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {

    Optional<PushSubscription> findByEndpoint(String endpoint);

    List<PushSubscription> findByUserId(Long userId);

    boolean existsByUserId(Long userId);

    @Modifying
    @Query("DELETE FROM PushSubscription s WHERE s.id = :id")
    int deleteGone(@Param("id") Long id);

    @Modifying
    @Query("DELETE FROM PushSubscription s WHERE s.id = :id AND s.user.id = :userId")
    int deleteByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

    @Modifying
    @Query("DELETE FROM PushSubscription s WHERE s.endpoint = :endpoint AND s.user.id = :userId")
    int deleteByEndpointAndUserId(@Param("endpoint") String endpoint, @Param("userId") Long userId);

    @Modifying
    @Query("DELETE FROM PushSubscription s WHERE s.user.id = :userId")
    int deleteByUserId(@Param("userId") Long userId);
}
