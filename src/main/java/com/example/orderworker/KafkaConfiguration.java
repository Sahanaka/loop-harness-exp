package com.example.orderworker;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.kafka.support.converter.StringJacksonJsonMessageConverter;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods = false)
class KafkaConfiguration {

	static final String ORDERS_TOPIC = "orders";

	@Bean
	NewTopic ordersTopic() {
		return TopicBuilder.name(ORDERS_TOPIC).build();
	}

	/**
	 * Converts JSON in the listener rather than in a Kafka deserializer, so a malformed
	 * record fails like any other listener error instead of being re-polled forever.
	 */
	@Bean
	RecordMessageConverter jsonMessageConverter() {
		return new StringJacksonJsonMessageConverter();
	}

	/**
	 * One attempt, then log and skip, which loses the failed message. Spring Kafka's own
	 * default is 10 attempts, which would hide the missing retry feature.
	 */
	@Bean
	CommonErrorHandler errorHandler() {
		return new DefaultErrorHandler(new FixedBackOff(0L, 0L));
	}

}
