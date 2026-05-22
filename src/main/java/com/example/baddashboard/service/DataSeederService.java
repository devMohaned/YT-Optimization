package com.example.baddashboard.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.SplittableRandom;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.example.baddashboard.dto.SeedResponse;
import com.example.baddashboard.dto.TableCountResponse;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DataSeederService {
	private final JdbcTemplate jdbc;

	@Value("${dashboard.seed.auto-run:false}")
	private boolean autoRun;

	@Value("${dashboard.seed.orders:500000}")
	private long defaultOrders;

	@Value("${dashboard.seed.random-seed:20260522}")
	private long randomSeed;

	@Value("${dashboard.seed.batch-size:5000}")
	private int batchSize;

	private static final String[] MERCHANTS = { "Tech Palace", "Style Hub", "Daily Market", "Game Zone", "Home Nest",
			"Edu Pro", "Travel Mate", "Beauty Box", "Bill Pay" };
	private static final String[] CATEGORIES = { "Electronics", "Fashion", "Groceries", "Beauty", "Gaming", "Furniture",
			"Travel", "Education", "Bills" };
	private static final String[] CHANNELS = { "WEB", "MOBILE", "POS", "API", "PARTNER" };
	private static final String[] CURRENCIES = { "EGP", "KES", "TZS", "MZN", "CDF", "LSL", "AED", "SAR" };
	private static final String[] ORDER_STATUSES = { "CREATED", "CONFIRMED", "COMPLETED", "CANCELLED", "REJECTED",
			"EXPIRED", "FAILED" };
	private static final int[] ORDER_WEIGHTS = { 8, 14, 45, 8, 7, 5, 13 };
	private static final int SYNTHETIC_USER_POOL = 150_000;

	@EventListener(ApplicationReadyEvent.class)
	public void autoSeed() {
		ensureOrdersTable();
		if (autoRun && counts().orders() == 0) {
			seed(defaultOrders, false);
		}
	}

	@CacheEvict(cacheNames = "badDashboardByRange", allEntries = true)
	public SeedResponse seed(long orders, boolean force) {
		Instant startedAt = Instant.now();
		ensureOrdersTable();

		TableCountResponse before = counts();
		if (!force && before.orders() > 0) {
			return new SeedResponse(before.orders(), Duration.between(startedAt, Instant.now()),
					"Data already exists. Use force=true to truncate and reseed.");
		}

		if (force) {
			clearAll();
		}

		seedOrders(orders);

		return new SeedResponse(orders, Duration.between(startedAt, Instant.now()),
				"Seed completed with random but constraint-safe order data.");
	}

	public TableCountResponse counts() {
		ensureOrdersTable();
		return new TableCountResponse(count("dashboard_order"));
	}

	@CacheEvict(cacheNames = "badDashboardByRange", allEntries = true)
	public void clearAll() {
		jdbc.execute("""
				DO $$
				DECLARE table_name text;
				BEGIN
				    FOR table_name IN
				        SELECT tablename
				        FROM pg_tables
				        WHERE schemaname = 'public'
				    LOOP
				        EXECUTE format('DROP TABLE IF EXISTS %I CASCADE', table_name);
				    END LOOP;
				END
				$$;
				""");
		ensureOrdersTable();
	}

	private void ensureOrdersTable() {
		jdbc.execute("""
				        CREATE TABLE IF NOT EXISTS dashboard_order (
				id BIGSERIAL PRIMARY KEY,
				order_reference VARCHAR(80) NOT NULL UNIQUE,
				user_id BIGINT NOT NULL,
				merchant_id BIGINT NOT NULL,
				merchant_name VARCHAR(120) NOT NULL,
				product_category VARCHAR(64) NOT NULL,
				channel VARCHAR(32) NOT NULL,
				currency VARCHAR(3) NOT NULL,
				amount NUMERIC(19, 2) NOT NULL,
				fee_amount NUMERIC(19, 2) NOT NULL,
				commission_amount NUMERIC(19, 2) NOT NULL,
				installment_count INTEGER NOT NULL,
				risk_score INTEGER NOT NULL,
				first_order BOOLEAN NOT NULL,
				status VARCHAR(32) NOT NULL,
				created_at TIMESTAMP NOT NULL,
				updated_at TIMESTAMP NOT NULL
				        )
				        """);

		// Core range predicate used by all dashboard queries.
		jdbc.execute("""
				CREATE INDEX IF NOT EXISTS idx_dashboard_order_created_at
				ON dashboard_order (created_at)
				""");

		// Drop old range-first composites if they exist.
		jdbc.execute("DROP INDEX IF EXISTS idx_dashboard_order_created_at_status");
		jdbc.execute("DROP INDEX IF EXISTS idx_dashboard_order_created_at_first_order");
		jdbc.execute("DROP INDEX IF EXISTS idx_dashboard_order_created_at_channel");
		jdbc.execute("DROP INDEX IF EXISTS idx_dashboard_order_created_at_category");

		// Equality-first, then range to match Postgres composite index leftmost rules.
		jdbc.execute("""
				CREATE INDEX IF NOT EXISTS idx_dashboard_order_status_created_at
				ON dashboard_order (status, created_at)
				""");

		jdbc.execute("""
				CREATE INDEX IF NOT EXISTS idx_dashboard_order_first_order_created_at
				ON dashboard_order (first_order, created_at)
				""");

		jdbc.execute("""
				CREATE INDEX IF NOT EXISTS idx_dashboard_order_channel_created_at
				ON dashboard_order (channel, created_at)
				""");

		jdbc.execute("""
				CREATE INDEX IF NOT EXISTS idx_dashboard_order_category_created_at
				ON dashboard_order (product_category, created_at)
				""");
	}

	private long count(String table) {
		Long value = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
		return value == null ? 0L : value;
	}

	private void seedOrders(long orders) {
		String sql = """
				INSERT INTO dashboard_order
				(order_reference, user_id, merchant_id, merchant_name, product_category, channel, currency,
				 amount, fee_amount, commission_amount, installment_count, risk_score, first_order, status, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				""";

		boolean[] seenUser = new boolean[SYNTHETIC_USER_POOL + 1];
		for (long start = 1; start <= orders; start += batchSize) {
			int size = (int) Math.min(batchSize, orders - start + 1);
			long batchStart = start;
			jdbc.batchUpdate(sql, new BatchPreparedStatementSetter() {
				@Override
				public void setValues(PreparedStatement ps, int i) throws SQLException {
					long orderId = batchStart + i;
					OrderSeed order = orderSeed(orderId);
					boolean firstOrder = false;
					int userIndex = (int) order.userId();
					if (!seenUser[userIndex]) {
						firstOrder = true;
						seenUser[userIndex] = true;
					}
					ps.setString(1, "ORD-" + orderId);
					ps.setLong(2, order.userId());
					ps.setLong(3, order.merchantId());
					ps.setString(4, order.merchantName());
					ps.setString(5, order.category());
					ps.setString(6, order.channel());
					ps.setString(7, order.currency());
					ps.setBigDecimal(8, order.amount());
					ps.setBigDecimal(9,
							order.amount().multiply(BigDecimal.valueOf(0.02)).setScale(2, RoundingMode.HALF_UP));
					ps.setBigDecimal(10,
							order.amount().multiply(BigDecimal.valueOf(0.05)).setScale(2, RoundingMode.HALF_UP));
					ps.setInt(11, order.installments());
					ps.setInt(12, order.riskScore());
					ps.setBoolean(13, firstOrder);
					ps.setString(14, order.status());
					setTimestamp(ps, 15, order.createdAt());
					setTimestamp(ps, 16, order.createdAt().plusSeconds(order.rnd().nextLong(60, 60 * 60 * 24 * 14)));
				}

				@Override
				public int getBatchSize() {
					return size;
				}
			});
		}
	}

	private OrderSeed orderSeed(long orderId) {
		SplittableRandom rnd = rnd(orderId, 2000);
		long userId = rnd.nextLong(1, SYNTHETIC_USER_POOL + 1L);
		String merchant = pick(rnd, MERCHANTS);
		String category = CATEGORIES[Math.abs(merchant.hashCode()) % CATEGORIES.length];
		BigDecimal amount = money(rnd, 5000, 2500000);
		Instant createdAt = randomPastInstant(rnd, 545);
		int installments = Integer
				.parseInt(weighted(rnd, new String[] { "1", "3", "6", "9", "12" }, new int[] { 58, 22, 10, 6, 4 }));
		return new OrderSeed(userId, rnd.nextLong(1, 3001), merchant, category, pick(rnd, CHANNELS),
				pick(rnd, CURRENCIES), amount, installments, rnd.nextInt(1, 101),
				weighted(rnd, ORDER_STATUSES, ORDER_WEIGHTS), createdAt, rnd);
	}

	private SplittableRandom rnd(long id, long salt) {
		return new SplittableRandom(randomSeed + (id * 31_415_926L) + salt);
	}

	private String pick(SplittableRandom rnd, String[] values) {
		return values[rnd.nextInt(values.length)];
	}

	private String weighted(SplittableRandom rnd, String[] values, int[] weights) {
		int total = 0;
		for (int weight : weights)
			total += weight;
		int value = rnd.nextInt(total);
		int running = 0;
		for (int i = 0; i < values.length; i++) {
			running += weights[i];
			if (value < running)
				return values[i];
		}
		return values[values.length - 1];
	}

	private BigDecimal money(SplittableRandom rnd, long minCents, long maxCents) {
		return BigDecimal.valueOf(rnd.nextLong(minCents, maxCents + 1), 2);
	}

	private Instant randomPastInstant(SplittableRandom rnd, int days) {
		long seconds = rnd.nextLong(0, days * 24L * 60 * 60);
		return Instant.now().minus(seconds, ChronoUnit.SECONDS);
	}

	private void setTimestamp(PreparedStatement ps, int index, Instant instant) throws SQLException {
		if (instant == null) {
			ps.setTimestamp(index, null);
		} else {
			ps.setTimestamp(index, Timestamp.from(instant));
		}
	}

	private record OrderSeed(long userId, long merchantId, String merchantName, String category, String channel,
			String currency, BigDecimal amount, int installments, int riskScore, String status, Instant createdAt,
			SplittableRandom rnd) {
	}
}
