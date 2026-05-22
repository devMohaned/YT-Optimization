package com.example.baddashboard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;

@SpringBootApplication
@EnableCaching
public class BadDashboardApplication {
	public static void main(String[] args) {
		SpringApplication.run(BadDashboardApplication.class, args);
	}
}
