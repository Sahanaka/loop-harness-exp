package com.example.orderworker;

import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OrderPlacedIntegrationTest {

	@Autowired
	KafkaTemplate<String, String> kafka;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	WireMockServer inventoryStub;

	@Test
	void orderPlacedEventBecomesARowAndReservesInventory() {
		String orderId = UUID.randomUUID().toString();

		kafka.send("orders", orderId, """
				{"orderId": "%s", "customerId": "customer-1", "sku": "sku-1", "quantity": 3}
				""".formatted(orderId));

		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
			assertThat(jdbc.sql("SELECT order_id, customer_id, sku, quantity FROM orders WHERE order_id = ?")
				.param(orderId)
				.query(OrderPlaced.class)
				.list()).containsExactly(new OrderPlaced(orderId, "customer-1", "sku-1", 3));
			inventoryStub.verify(1, postRequestedFor(urlEqualTo("/reservations")).withRequestBody(equalToJson("""
					{"orderId": "%s", "sku": "sku-1", "quantity": 3}
					""".formatted(orderId))));
		});
	}

}
