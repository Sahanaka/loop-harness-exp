package com.example.orderworker;

import static com.github.tomakehurst.wiremock.client.WireMock.created;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	KafkaContainer kafkaContainer() {
		return new KafkaContainer("apache/kafka-native:4.4.0");
	}

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer("postgres:18.7-alpine");
	}

	@Bean(initMethod = "start", destroyMethod = "stop")
	WireMockServer inventoryStub() {
		// WireMock drops streamed request bodies when the JDK HTTP client upgrades to cleartext HTTP/2.
		WireMockServer server = new WireMockServer(wireMockConfig().dynamicPort().http2PlainDisabled(true));
		server.stubFor(post("/reservations").willReturn(created()));
		return server;
	}

	@Bean
	DynamicPropertyRegistrar inventoryProperties(WireMockServer inventoryStub) {
		return registry -> registry.add("inventory.base-url", inventoryStub::baseUrl);
	}

}
