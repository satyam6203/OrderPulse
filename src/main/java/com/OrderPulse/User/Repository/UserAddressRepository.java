package com.OrderPulse.User.Repository;

import com.OrderPulse.User.Models.UserAddress;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAddressRepository extends JpaRepository<UserAddress, UUID> {

    List<UserAddress> findByUserIdOrderByDefaultAddressDescCreatedAtDesc(UUID userId);

    Optional<UserAddress> findByIdAndUserId(UUID id, UUID userId);

    Optional<UserAddress> findByUserIdAndDefaultAddressTrue(UUID userId);

    long countByUserId(UUID userId);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE UserAddress a SET a.defaultAddress = false WHERE a.user.id = :userId AND a.defaultAddress = true")
    int clearDefaultAddresses(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE UserAddress a SET a.defaultAddress = false WHERE a.user.id = :userId AND a.defaultAddress = true AND a.id <> :excludeId")
    int clearOtherDefaultAddresses(@Param("userId") UUID userId, @Param("excludeId") UUID excludeId);
}
