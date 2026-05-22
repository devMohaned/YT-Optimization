package com.example.baddashboard.service;

import java.util.concurrent.atomic.AtomicInteger;

public class BadSqlMeter {
	private final AtomicInteger count = new AtomicInteger();

	public void increment() {
		count.incrementAndGet();
	}

	public int value() {
		return count.get();
	}
}
