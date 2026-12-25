package com.example.orderworker;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {

	private final JdbcClient jdbc;

	public OrderRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(OrderPlaced order) {
		jdbc.sql("""
				INSERT INTO orders (order_id, customer_id, sku, quantity)
				VALUES (:orderId, :customerId, :sku, :quantity)
				""")
			.paramSource(order)
			.update();
	}

}
