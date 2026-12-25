package com.example.orderworker;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class InventoryClient {

	private final RestClient http;

	public InventoryClient(RestClient.Builder builder, @Value("${inventory.base-url}") String baseUrl) {
		this.http = builder.baseUrl(baseUrl).build();
	}

	/** Throws a {@link org.springframework.web.client.RestClientException} on any 4xx, 5xx or I/O failure. */
	public void reserve(OrderPlaced order) {
		http.post()
			.uri("/reservations")
			.body(new Reservation(order.orderId(), order.sku(), order.quantity()))
			.retrieve()
			.toBodilessEntity();
	}

	private record Reservation(String orderId, String sku, int quantity) {
	}

}
