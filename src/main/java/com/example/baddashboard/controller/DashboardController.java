package com.example.baddashboard.controller;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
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
		return Map.of("warning", "These queries are shaped for equality-first composite indexes.", "patterns",
				List.of("WHERE status = ? AND created_at >= ? AND created_at < ?",
						"WHERE first_order = true AND created_at >= ? AND created_at < ?",
						"WHERE channel = ? AND created_at >= ? AND created_at < ?",
						"WHERE product_category = ? AND created_at >= ? AND created_at < ?",
						"Daily trend still uses a pure created_at range + GROUP BY day"));
	}

	@GetMapping("/bad/explain-analyze")
	public Map<String, Object> badDashboardExplainAnalyze(@RequestParam(required = false) String from,
			@RequestParam(required = false) String to) {
		Instant toInstant = to == null || to.isBlank() ? Instant.now() : Instant.parse(to);
		Instant fromInstant = from == null || from.isBlank() ? toInstant.minus(30, ChronoUnit.DAYS)
				: Instant.parse(from);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("from", fromInstant.toString());
		response.put("to", toInstant.toString());
		response.put("note", "EXPLAIN ANALYZE executes the queries and can be heavy on large datasets.");
		response.put("plans", badDashboardService.explainAnalyze(fromInstant, toInstant));
		return response;
	}
}
