package com.example.orderworker;

public record OrderPlaced(String orderId, String customerId, String sku, int quantity) {
}
