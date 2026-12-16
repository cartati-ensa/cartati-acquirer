package com.cartati.merchant.customer.dto;

import com.cartati.merchant.customer.Customer;
import java.util.UUID;

public record CustomerResponse(UUID id, String fullName, String email) {
    public static CustomerResponse from(Customer c) {
        return new CustomerResponse(c.getId(), c.getFullName(), c.getEmail());
    }
}
