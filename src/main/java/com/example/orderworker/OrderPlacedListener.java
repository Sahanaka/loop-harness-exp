package com.example.orderworker;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderPlacedListener {

	private final OrderRepository orders;

	private final InventoryClient inventory;

	public OrderPlacedListener(OrderRepository orders, InventoryClient inventory) {
		this.orders = orders;
		this.inventory = inventory;
	}

	@KafkaListener(topics = KafkaConfiguration.ORDERS_TOPIC)
	public void onOrderPlaced(OrderPlaced order) {
		orders.insert(order);
		inventory.reserve(order);
	}

}
