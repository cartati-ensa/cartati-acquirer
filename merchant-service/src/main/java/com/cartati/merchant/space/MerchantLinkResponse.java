package com.cartati.merchant.space;

import java.util.UUID;

public record MerchantLinkResponse(String merchantId, UUID userId) {
}
