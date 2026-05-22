package com.example.baddashboard.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record DashboardResponse(OrdersSection orders, BadQueryDebug debug) {
	public record OrdersSection(long totalOrders, long createdOrders, long confirmedOrders, long completedOrders,
			long cancelledOrders, long rejectedOrders, long expiredOrders, long failedOrders, long firstOrders,
			BigDecimal grossOrderAmount, BigDecimal averageOrderAmount, BigDecimal totalFees,
			BigDecimal totalCommission, Map<String, Long> countByChannel, Map<String, Long> countByCategory,
			List<DailyMetric> dailyOrderCount) {
	}

	public record DailyMetric(String day, long value) {
	}

	public record BadQueryDebug(int sqlStatementsExecuted, String badnessMode, List<String> sampleBadPatterns) {
	}
}
