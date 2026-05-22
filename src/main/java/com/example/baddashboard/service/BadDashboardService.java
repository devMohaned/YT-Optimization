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

	private static final List<String> CHANNELS = List.of("WEB", "MOBILE", "POS", "API", "PARTNER");
	private static final List<String> CATEGORIES = List.of("Electronics", "Fashion", "Groceries", "Beauty", "Gaming",
			"Furniture", "Travel", "Education", "Bills");

	public DashboardResponse loadDashboard(Instant from, Instant to) {
		if (!badModeEnabled) {
			throw new IllegalStateException("Bad dashboard mode is disabled. Enable dashboard.bad.enabled=true.");
		}

		BadSqlMeter meter = new BadSqlMeter();
		OrdersSection orders = optimizedOrders(from, to, meter);

		return new DashboardResponse(orders,
				new BadQueryDebug(meter.value(), "BETTER_SQL_FEWER_ROUND_TRIPS",
						List.of("Single aggregate statement computes all high-level counters and sums.",
								"Status counters use COUNT(*) FILTER (WHERE ...) in one query.",
								"Channel and category maps use grouped queries instead of one query per value.",
								"Daily counts use generate_series with one grouped query and a left join.")));
	}

	private OrdersSection optimizedOrders(Instant from, Instant to, BadSqlMeter meter) {
		OrdersAggregates aggregates = aggregateOrdersInOneQuery(from, to, meter);
		Map<String, Long> byChannel = groupedCountByColumn("channel", CHANNELS, from, to, meter);
		Map<String, Long> byCategory = groupedCountByColumn("product_category", CATEGORIES, from, to, meter);
		List<DailyMetric> daily = dailyCountsInOneQuery(from, to, 14, meter);

		return new OrdersSection(aggregates.totalOrders(), aggregates.createdOrders(), aggregates.confirmedOrders(),
				aggregates.completedOrders(), aggregates.cancelledOrders(), aggregates.rejectedOrders(),
				aggregates.expiredOrders(), aggregates.failedOrders(), aggregates.firstOrders(),
				aggregates.grossOrderAmount(), aggregates.averageOrderAmount(), aggregates.totalFees(),
				aggregates.totalCommission(), byChannel, byCategory, daily);
	}

	private OrdersAggregates aggregateOrdersInOneQuery(Instant from, Instant to, BadSqlMeter meter) {
		String sql = """
				SELECT
				    COUNT(*) AS total_orders,
				    COUNT(*) FILTER (WHERE status = 'CREATED') AS created_orders,
				    COUNT(*) FILTER (WHERE status = 'CONFIRMED') AS confirmed_orders,
				    COUNT(*) FILTER (WHERE status = 'COMPLETED') AS completed_orders,
				    COUNT(*) FILTER (WHERE status = 'CANCELLED') AS cancelled_orders,
				    COUNT(*) FILTER (WHERE status = 'REJECTED') AS rejected_orders,
				    COUNT(*) FILTER (WHERE status = 'EXPIRED') AS expired_orders,
				    COUNT(*) FILTER (WHERE status = 'FAILED') AS failed_orders,
				    COUNT(*) FILTER (WHERE first_order = true) AS first_orders,
				    COALESCE(SUM(amount), 0) AS gross_order_amount,
				    COALESCE(AVG(amount), 0) AS average_order_amount,
				    COALESCE(SUM(fee_amount), 0) AS total_fees,
				    COALESCE(SUM(commission_amount), 0) AS total_commission
				FROM dashboard_order
				WHERE created_at >= ? AND created_at < ?
				""";

		meter.increment();
		OrdersAggregates result = jdbc.queryForObject(sql,
				(rs, rowNum) -> new OrdersAggregates(rs.getLong("total_orders"), rs.getLong("created_orders"),
						rs.getLong("confirmed_orders"), rs.getLong("completed_orders"), rs.getLong("cancelled_orders"),
						rs.getLong("rejected_orders"), rs.getLong("expired_orders"), rs.getLong("failed_orders"),
						rs.getLong("first_orders"), rs.getBigDecimal("gross_order_amount"),
						rs.getBigDecimal("average_order_amount"), rs.getBigDecimal("total_fees"),
						rs.getBigDecimal("total_commission")),
				Timestamp.from(from), Timestamp.from(to));

		if (result == null) {
			return new OrdersAggregates(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, BigDecimal.ZERO, BigDecimal.ZERO,
					BigDecimal.ZERO, BigDecimal.ZERO);
		}
		return result;
	}

	private Map<String, Long> groupedCountByColumn(String column, List<String> knownValues, Instant from, Instant to,
			BadSqlMeter meter) {
		String sql = """
				SELECT %s AS key, COUNT(*) AS value
				FROM dashboard_order
				WHERE created_at >= ? AND created_at < ?
				GROUP BY %s
				""".formatted(column, column);

		meter.increment();
		List<ValueCount> rows = jdbc.query(sql,
				(rs, rowNum) -> new ValueCount(rs.getString("key"), rs.getLong("value")), Timestamp.from(from),
				Timestamp.from(to));

		Map<String, Long> result = new LinkedHashMap<>();
		for (String value : knownValues) {
			result.put(value, 0L);
		}
		for (ValueCount row : rows) {
			if (result.containsKey(row.key())) {
				result.put(row.key(), row.value());
			}
		}
		return result;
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

	private record OrdersAggregates(long totalOrders, long createdOrders, long confirmedOrders, long completedOrders,
			long cancelledOrders, long rejectedOrders, long expiredOrders, long failedOrders, long firstOrders,
			BigDecimal grossOrderAmount, BigDecimal averageOrderAmount, BigDecimal totalFees,
			BigDecimal totalCommission) {
	}

	private record ValueCount(String key, long value) {
	}
}
