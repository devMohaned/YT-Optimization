package com.example.baddashboard.dto;

import java.time.Duration;

public record SeedResponse(long orders, Duration duration, String note) {
}
