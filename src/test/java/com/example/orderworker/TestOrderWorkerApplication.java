package com.example.orderworker;

import org.springframework.boot.SpringApplication;

public class TestOrderWorkerApplication {

	public static void main(String[] args) {
		SpringApplication.from(OrderWorkerApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
