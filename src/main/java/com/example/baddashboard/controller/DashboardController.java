package com.example.baddashboard.controller;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.baddashboard.dto.DashboardResponse;
import com.example.baddashboard.service.BadDashboardService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
public class DashboardController {
	private final BadDashboardService badDashboardService;

	@GetMapping("/bad")
	public DashboardResponse badDashboard(@RequestParam(required = false) String from,
			@RequestParam(required = false) String to) {
		Instant toInstant = to == null || to.isBlank() ? Instant.now() : Instant.parse(to);
		Instant fromInstant = from == null || from.isBlank() ? toInstant.minus(30, ChronoUnit.DAYS)
				: Instant.parse(from);
		return badDashboardService.loadDashboard(fromInstant, toInstant);
	}

	@GetMapping("/bad/sql-samples")
	public Map<String, Object> badSqlSamples() {
		return Map.of("warning",
				"These are intentionally bad. Do not copy into production unless you enjoy database fires.", "patterns",
				List.of("WITH sorted_all AS MATERIALIZED (SELECT * FROM dashboard_order ORDER BY created_at DESC) SELECT COUNT(*) FROM sorted_all WHERE created_at >= ? AND created_at < ?",
						"WITH sorted_all AS MATERIALIZED (SELECT * FROM dashboard_order ORDER BY created_at DESC) SELECT COUNT(*) FROM sorted_all WHERE LOWER(CAST(status AS TEXT)) = LOWER(?)",
						"Loop order statuses and run one COUNT query per status instead of GROUP BY",
						"SELECT amount FROM dashboard_order ... then sum all rows in Java instead of SELECT SUM(amount)",
						"SELECT fee_amount and commission_amount separately and aggregate in Java"));
	}
}
