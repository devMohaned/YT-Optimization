package com.example.baddashboard.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.example.baddashboard.dto.DashboardResponse;
import com.example.baddashboard.dto.DashboardResponse.BadQueryDebug;
import com.example.baddashboard.dto.DashboardResponse.DailyMetric;
import com.example.baddashboard.dto.DashboardResponse.OrdersSection;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class BadDashboardService {
	private final JdbcTemplate jdbc;
	@Value("${dashboard.bad.enabled:true}")
	private boolean badModeEnabled;

	private static final List<String> CHANNELS = List.of("WEB", "MOBILE", "POS", "API", "PARTNER");
	private static final List<String> CATEGORIES = List.of("Electronics", "Fashion", "Groceries", "Beauty", "Gaming",
			"Furniture", "Travel", "Education", "Bills");

	public DashboardResponse loadDashboard(Instant from, Instant to) {
		if (!badModeEnabled) {
			throw new IllegalStateException("Bad dashboard mode is disabled. Enable dashboard.bad.enabled=true.");
		}

		BadSqlMeter meter = new BadSqlMeter();
		OrdersSection orders = orders(from, to, meter);

		return new DashboardResponse(orders, new BadQueryDebug(meter.value(), "DELIBERATELY_BAD_SQL_FOR_DEMO_ONLY",
				List.of("Every response field uses its own SQL statement.",
						"Whole table is sorted inside a MATERIALIZED CTE before filtering.",
						"LOWER(CAST(column AS TEXT)) is used around status filters.",
						"Several totals are calculated in Java after loading many rows.",
						"Maps are calculated by looping known values and issuing one query per value instead of GROUP BY.")));
	}

	private OrdersSection orders(Instant from, Instant to, BadSqlMeter meter) {
		long total = countBetween("dashboard_order", from, to, meter);
		long created = countStatus("dashboard_order", "status", "CREATED", from, to, meter);
		long confirmed = countStatus("dashboard_order", "status", "CONFIRMED", from, to, meter);
		long completed = countStatus("dashboard_order", "status", "COMPLETED", from, to, meter);
		long cancelled = countStatus("dashboard_order", "status", "CANCELLED", from, to, meter);
		long rejected = countStatus("dashboard_order", "status", "REJECTED", from, to, meter);
		long expired = countStatus("dashboard_order", "status", "EXPIRED", from, to, meter);
		long failed = countStatus("dashboard_order", "status", "FAILED", from, to, meter);
		long firstOrders = countBoolean("dashboard_order", "first_order", true, from, to, meter);
		BigDecimal gross = sumColumnJavaSide("dashboard_order", "amount", from, to, meter);
		BigDecimal avg = avgColumnJavaSide("dashboard_order", "amount", from, to, meter);
		BigDecimal fees = sumColumnJavaSide("dashboard_order", "fee_amount", from, to, meter);
		BigDecimal commission = sumColumnJavaSide("dashboard_order", "commission_amount", from, to, meter);
		Map<String, Long> byChannel = countMapByValues("dashboard_order", "channel", CHANNELS, from, to, meter);
		Map<String, Long> byCategory = countMapByValues("dashboard_order", "product_category", CATEGORIES, from, to,
				meter);
		List<DailyMetric> daily = dailyCountsVeryBad("dashboard_order", from, to, 14, meter);
		return new OrdersSection(total, created, confirmed, completed, cancelled, rejected, expired, failed,
				firstOrders, gross, avg, fees, commission, byChannel, byCategory, daily);
	}

	private long countBetween(String table, Instant from, Instant to, BadSqlMeter meter) {
		String sql = "WITH sorted_all AS MATERIALIZED (SELECT * FROM " + table + " ORDER BY created_at DESC) "
				+ "SELECT COUNT(*) FROM sorted_all WHERE created_at >= ? AND created_at < ?";
		return queryForLong(sql, meter, Timestamp.from(from), Timestamp.from(to));
	}

	private long countStatus(String table, String column, String status, Instant from, Instant to, BadSqlMeter meter) {
		String sql = "WITH sorted_all AS MATERIALIZED (SELECT * FROM " + table + " ORDER BY created_at DESC) "
				+ "SELECT COUNT(*) FROM sorted_all WHERE created_at >= ? AND created_at < ? " + "AND LOWER(CAST("
				+ column + " AS TEXT)) = LOWER(?)";
		return queryForLong(sql, meter, Timestamp.from(from), Timestamp.from(to), status);
	}

	private long countBoolean(String table, String column, boolean value, Instant from, Instant to, BadSqlMeter meter) {
		String sql = "WITH sorted_all AS MATERIALIZED (SELECT * FROM " + table + " ORDER BY created_at DESC) "
				+ "SELECT COUNT(*) FROM sorted_all WHERE created_at >= ? AND created_at < ? AND CAST(" + column
				+ " AS TEXT) = ?";
		return queryForLong(sql, meter, Timestamp.from(from), Timestamp.from(to), String.valueOf(value));
	}

	private Map<String, Long> countMapByValues(String table, String column, List<String> values, Instant from,
			Instant to, BadSqlMeter meter) {
		Map<String, Long> result = new LinkedHashMap<>();
		for (String value : values) {
			result.put(value, countStatus(table, column, value, from, to, meter));
		}
		return result;
	}

	private BigDecimal sumColumnJavaSide(String table, String column, Instant from, Instant to, BadSqlMeter meter) {
		String sql = "WITH sorted_all AS MATERIALIZED (SELECT * FROM " + table + " ORDER BY created_at DESC) "
				+ "SELECT " + column + " FROM sorted_all WHERE created_at >= ? AND created_at < ?";
		meter.increment();
		List<BigDecimal> values = jdbc.queryForList(sql, BigDecimal.class, Timestamp.from(from), Timestamp.from(to));
		return values.stream().filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private BigDecimal avgColumnJavaSide(String table, String column, Instant from, Instant to, BadSqlMeter meter) {
		String sql = "WITH sorted_all AS MATERIALIZED (SELECT * FROM " + table + " ORDER BY created_at DESC) "
				+ "SELECT " + column + " FROM sorted_all WHERE created_at >= ? AND created_at < ?";
		meter.increment();
		List<BigDecimal> values = jdbc.queryForList(sql, BigDecimal.class, Timestamp.from(from), Timestamp.from(to));
		if (values.isEmpty())
			return BigDecimal.ZERO;
		BigDecimal sum = values.stream().filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
		return sum.divide(BigDecimal.valueOf(values.size()), 2, java.math.RoundingMode.HALF_UP);
	}

	private List<DailyMetric> dailyCountsVeryBad(String table, Instant from, Instant to, int days, BadSqlMeter meter) {
		List<DailyMetric> result = new ArrayList<>();
		LocalDate end = LocalDate.ofInstant(to, ZoneOffset.UTC);
		LocalDate start = end.minusDays(days - 1L);
		for (int i = 0; i < days; i++) {
			LocalDate day = start.plusDays(i);
			Instant dayStart = day.atStartOfDay().toInstant(ZoneOffset.UTC);
			Instant dayEnd = day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
			Instant effectiveStart = dayStart.isBefore(from) ? from : dayStart;
			Instant effectiveEnd = dayEnd.isAfter(to) ? to : dayEnd;
			if (effectiveStart.isBefore(effectiveEnd)) {
				result.add(new DailyMetric(day.toString(), countBetween(table, effectiveStart, effectiveEnd, meter)));
			} else {
				result.add(new DailyMetric(day.toString(), 0));
			}
		}
		return result;
	}

	private long queryForLong(String sql, BadSqlMeter meter, Object... args) {
		meter.increment();
		Long value = jdbc.queryForObject(sql, Long.class, args);
		return value == null ? 0L : value;
	}
}
