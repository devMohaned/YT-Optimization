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
		return Map.of("warning", "These are optimized replacements focused on fewer round trips.", "patterns",
				List.of("Single aggregate query with COUNT(*) FILTER (WHERE status = ...), SUM(...), AVG(...)",
						"GROUP BY channel once for all channel counters",
						"GROUP BY product_category once for all category counters",
						"generate_series + one grouped daily count query instead of one query per day"));
	}
}
