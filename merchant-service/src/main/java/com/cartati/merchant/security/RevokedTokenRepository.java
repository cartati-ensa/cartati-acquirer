package com.cartati.merchant.security;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface RevokedTokenRepository extends JpaRepository<RevokedToken, String> {

    @Transactional
    long deleteByExpiresAtBefore(Instant instant);
}
