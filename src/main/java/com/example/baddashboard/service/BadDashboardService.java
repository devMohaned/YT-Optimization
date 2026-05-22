package com.example.baddashboard.service;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

	private static final List<String> ORDER_STATUSES = List.of("CREATED", "CONFIRMED", "COMPLETED", "CANCELLED",
			"REJECTED", "EXPIRED", "FAILED");
	private static final List<String> CHANNELS = List.of("WEB", "MOBILE", "POS", "API", "PARTNER");
	private static final List<String> CATEGORIES = List.of("Electronics", "Fashion", "Groceries", "Beauty", "Gaming",
			"Furniture", "Travel", "Education", "Bills");

	public DashboardResponse loadDashboard(Instant from, Instant to) {
		if (!badModeEnabled) {
			throw new IllegalStateException("Bad dashboard mode is disabled. Enable dashboard.bad.enabled=true.");
		}

		BadSqlMeter meter = new BadSqlMeter();
		OrdersSection orders = optimizedOrders(from, to, meter);

		return new DashboardResponse(orders, new BadQueryDebug(meter.value(), "EQUALITY_THEN_RANGE",
				List.of("Composite indexes are defined as equality column first, then created_at range.",
						"Status, first_order, channel, and category queries all use equality + date range predicates.",
						"Daily counts remain a pure date-range aggregation with generate_series.")));
	}

	public Map<String, List<String>> explainAnalyze(Instant from, Instant to) {
		if (!badModeEnabled) {
			throw new IllegalStateException("Bad dashboard mode is disabled. Enable dashboard.bad.enabled=true.");
		}

		LocalDate end = LocalDate.ofInstant(to, ZoneOffset.UTC);
		LocalDate start = end.minusDays(14 - 1L);
		Timestamp fromTs = Timestamp.from(from);
		Timestamp toTs = Timestamp.from(to);

		Map<String, List<String>> plans = new LinkedHashMap<>();

		plans.put("core_aggregates", explain("""
				SELECT
				    COUNT(*) AS total_orders,
				    COALESCE(SUM(amount), 0) AS gross_order_amount,
				    COALESCE(AVG(amount), 0) AS average_order_amount,
				    COALESCE(SUM(fee_amount), 0) AS total_fees,
				    COALESCE(SUM(commission_amount), 0) AS total_commission
				FROM dashboard_order
				WHERE created_at >= ? AND created_at < ?
				""", fromTs, toTs));

		plans.put("status_counts_eq_then_range",
				explain("""
						WITH keys(status) AS (
						    VALUES ('CREATED'), ('CONFIRMED'), ('COMPLETED'), ('CANCELLED'), ('REJECTED'), ('EXPIRED'), ('FAILED')
						)
						SELECT keys.status, COALESCE(COUNT(o.id), 0) AS value
						FROM keys
						LEFT JOIN dashboard_order o
						    ON o.status = keys.status
						   AND o.created_at >= ?
						   AND o.created_at < ?
						GROUP BY keys.status
						""",
						fromTs, toTs));

		plans.put("first_order_eq_then_range", explain("""
				SELECT COUNT(*) AS value
				FROM dashboard_order
				WHERE first_order = true
				  AND created_at >= ?
				  AND created_at < ?
				""", fromTs, toTs));

		plans.put("channel_counts_eq_then_range", explain("""
				WITH keys(channel) AS (
				    VALUES ('WEB'), ('MOBILE'), ('POS'), ('API'), ('PARTNER')
				)
				SELECT keys.channel, COALESCE(COUNT(o.id), 0) AS value
				FROM keys
				LEFT JOIN dashboard_order o
				    ON o.channel = keys.channel
				   AND o.created_at >= ?
				   AND o.created_at < ?
				GROUP BY keys.channel
				""", fromTs, toTs));

		plans.put("category_counts_eq_then_range", explain("""
				WITH keys(category) AS (
				    VALUES ('Electronics'), ('Fashion'), ('Groceries'), ('Beauty'), ('Gaming'),
				           ('Furniture'), ('Travel'), ('Education'), ('Bills')
				)
				SELECT keys.category, COALESCE(COUNT(o.id), 0) AS value
				FROM keys
				LEFT JOIN dashboard_order o
				    ON o.product_category = keys.category
				   AND o.created_at >= ?
				   AND o.created_at < ?
				GROUP BY keys.category
				""", fromTs, toTs));

		plans.put("daily_counts", explain("""
				WITH days AS (
				    SELECT generate_series(?::date, ?::date, interval '1 day')::date AS day
				),
				counts AS (
				    SELECT date_trunc('day', created_at)::date AS day, COUNT(*) AS value
				    FROM dashboard_order
				    WHERE created_at >= ? AND created_at < ?
				    GROUP BY date_trunc('day', created_at)::date
				)
				SELECT days.day, COALESCE(counts.value, 0) AS value
				FROM days
				LEFT JOIN counts ON counts.day = days.day
				ORDER BY days.day
				""", Date.valueOf(start), Date.valueOf(end), fromTs, toTs));

		return plans;
	}

	private OrdersSection optimizedOrders(Instant from, Instant to, BadSqlMeter meter) {
		CoreAggregates core = coreAggregates(from, to, meter);
		Map<String, Long> statusCounts = countByStatusEqualityThenRange(from, to, meter);
		long firstOrders = countFirstOrdersEqualityThenRange(from, to, meter);
		Map<String, Long> byChannel = countByChannelEqualityThenRange(from, to, meter);
		Map<String, Long> byCategory = countByCategoryEqualityThenRange(from, to, meter);
		List<DailyMetric> daily = dailyCountsInOneQuery(from, to, 14, meter);

		return new OrdersSection(core.totalOrders(), read(statusCounts, "CREATED"), read(statusCounts, "CONFIRMED"),
				read(statusCounts, "COMPLETED"), read(statusCounts, "CANCELLED"), read(statusCounts, "REJECTED"),
				read(statusCounts, "EXPIRED"), read(statusCounts, "FAILED"), firstOrders, core.grossOrderAmount(),
				core.averageOrderAmount(), core.totalFees(), core.totalCommission(), byChannel, byCategory, daily);
	}

	private CoreAggregates coreAggregates(Instant from, Instant to, BadSqlMeter meter) {
		String sql = """
				SELECT
				    COUNT(*) AS total_orders,
				    COALESCE(SUM(amount), 0) AS gross_order_amount,
				    COALESCE(AVG(amount), 0) AS average_order_amount,
				    COALESCE(SUM(fee_amount), 0) AS total_fees,
				    COALESCE(SUM(commission_amount), 0) AS total_commission
				FROM dashboard_order
				WHERE created_at >= ? AND created_at < ?
				""";

		meter.increment();
		CoreAggregates result = jdbc.queryForObject(sql,
				(rs, rowNum) -> new CoreAggregates(rs.getLong("total_orders"), rs.getBigDecimal("gross_order_amount"),
						rs.getBigDecimal("average_order_amount"), rs.getBigDecimal("total_fees"),
						rs.getBigDecimal("total_commission")),
				Timestamp.from(from), Timestamp.from(to));

		if (result == null) {
			return new CoreAggregates(0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
		}
		return result;
	}

	private Map<String, Long> countByStatusEqualityThenRange(Instant from, Instant to, BadSqlMeter meter) {
		String sql = """
				WITH keys(status) AS (
				    VALUES ('CREATED'), ('CONFIRMED'), ('COMPLETED'), ('CANCELLED'), ('REJECTED'), ('EXPIRED'), ('FAILED')
				)
				SELECT keys.status, COALESCE(COUNT(o.id), 0) AS value
				FROM keys
				LEFT JOIN dashboard_order o
				    ON o.status = keys.status
				   AND o.created_at >= ?
				   AND o.created_at < ?
				GROUP BY keys.status
				""";

		meter.increment();
		List<ValueCount> rows = jdbc.query(sql,
				(rs, rowNum) -> new ValueCount(rs.getString("status"), rs.getLong("value")), Timestamp.from(from),
				Timestamp.from(to));
		return fillMap(ORDER_STATUSES, rows);
	}

	private long countFirstOrdersEqualityThenRange(Instant from, Instant to, BadSqlMeter meter) {
		String sql = """
				SELECT COUNT(*) AS value
				FROM dashboard_order
				WHERE first_order = true
				  AND created_at >= ?
				  AND created_at < ?
				""";

		meter.increment();
		Long value = jdbc.queryForObject(sql, Long.class, Timestamp.from(from), Timestamp.from(to));
		return value == null ? 0L : value;
	}

	private Map<String, Long> countByChannelEqualityThenRange(Instant from, Instant to, BadSqlMeter meter) {
		String sql = """
				WITH keys(channel) AS (
				    VALUES ('WEB'), ('MOBILE'), ('POS'), ('API'), ('PARTNER')
				)
				SELECT keys.channel, COALESCE(COUNT(o.id), 0) AS value
				FROM keys
				LEFT JOIN dashboard_order o
				    ON o.channel = keys.channel
				   AND o.created_at >= ?
				   AND o.created_at < ?
				GROUP BY keys.channel
				""";

		meter.increment();
		List<ValueCount> rows = jdbc.query(sql,
				(rs, rowNum) -> new ValueCount(rs.getString("channel"), rs.getLong("value")), Timestamp.from(from),
				Timestamp.from(to));
		return fillMap(CHANNELS, rows);
	}

	private Map<String, Long> countByCategoryEqualityThenRange(Instant from, Instant to, BadSqlMeter meter) {
		String sql = """
				WITH keys(category) AS (
				    VALUES ('Electronics'), ('Fashion'), ('Groceries'), ('Beauty'), ('Gaming'),
				           ('Furniture'), ('Travel'), ('Education'), ('Bills')
				)
				SELECT keys.category, COALESCE(COUNT(o.id), 0) AS value
				FROM keys
				LEFT JOIN dashboard_order o
				    ON o.product_category = keys.category
				   AND o.created_at >= ?
				   AND o.created_at < ?
				GROUP BY keys.category
				""";

		meter.increment();
		List<ValueCount> rows = jdbc.query(sql,
				(rs, rowNum) -> new ValueCount(rs.getString("category"), rs.getLong("value")), Timestamp.from(from),
				Timestamp.from(to));
		return fillMap(CATEGORIES, rows);
	}

	private List<DailyMetric> dailyCountsInOneQuery(Instant from, Instant to, int days, BadSqlMeter meter) {
		LocalDate end = LocalDate.ofInstant(to, ZoneOffset.UTC);
		LocalDate start = end.minusDays(days - 1L);

		String sql = """
				WITH days AS (
				    SELECT generate_series(?::date, ?::date, interval '1 day')::date AS day
				),
				counts AS (
				    SELECT date_trunc('day', created_at)::date AS day, COUNT(*) AS value
				    FROM dashboard_order
				    WHERE created_at >= ? AND created_at < ?
				    GROUP BY date_trunc('day', created_at)::date
				)
				SELECT days.day, COALESCE(counts.value, 0) AS value
				FROM days
				LEFT JOIN counts ON counts.day = days.day
				ORDER BY days.day
				""";

		meter.increment();
		return jdbc.query(sql,
				(rs, rowNum) -> new DailyMetric(rs.getDate("day").toLocalDate().toString(), rs.getLong("value")),
				Date.valueOf(start), Date.valueOf(end), Timestamp.from(from), Timestamp.from(to));
	}

	private Map<String, Long> fillMap(List<String> keys, List<ValueCount> rows) {
		Map<String, Long> result = new LinkedHashMap<>();
		for (String key : keys) {
			result.put(key, 0L);
		}
		for (ValueCount row : rows) {
			if (result.containsKey(row.key())) {
				result.put(row.key(), row.value());
			}
		}
		return result;
	}

	private long read(Map<String, Long> values, String key) {
		Long value = values.get(key);
		return value == null ? 0L : value;
	}

	private List<String> explain(String sql, Object... args) {
		String explainSql = "EXPLAIN (ANALYZE, BUFFERS, VERBOSE, COSTS, SUMMARY, FORMAT TEXT) " + sql;
		return jdbc.query(explainSql, (rs, rowNum) -> rs.getString(1), args);
	}

	private record CoreAggregates(long totalOrders, BigDecimal grossOrderAmount, BigDecimal averageOrderAmount,
			BigDecimal totalFees, BigDecimal totalCommission) {
	}

	private record ValueCount(String key, long value) {
	}
}
