package com.cartati.merchant.space;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MerchantUserRepository extends JpaRepository<MerchantUser, UUID> {
}
