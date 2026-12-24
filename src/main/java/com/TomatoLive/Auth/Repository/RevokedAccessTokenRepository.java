package com.TomatoLive.Auth.Repository;

import com.TomatoLive.Auth.Models.RevokedAccessToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface RevokedAccessTokenRepository extends JpaRepository<RevokedAccessToken, UUID> {

    boolean existsByJti(String jti);

    long deleteByExpiresAtBefore(Instant cutoff);
}
