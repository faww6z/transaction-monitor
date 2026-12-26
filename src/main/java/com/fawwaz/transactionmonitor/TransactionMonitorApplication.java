package com.fawwaz.transactionmonitor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class TransactionMonitorApplication {
	public static void main(String[] args) {
		SpringApplication.run(TransactionMonitorApplication.class, args);
	}
}

