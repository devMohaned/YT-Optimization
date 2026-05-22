package com.example.baddashboard.controller;

import org.springframework.web.bind.annotation.*;

import com.example.baddashboard.dto.SeedResponse;
import com.example.baddashboard.dto.TableCountResponse;
import com.example.baddashboard.service.DataSeederService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/seed")
@RequiredArgsConstructor
public class SeedController {
	private final DataSeederService dataSeederService;

	@PostMapping("/run")
	public SeedResponse run(@RequestParam(defaultValue = "2000000") long orders,
			@RequestParam(defaultValue = "false") boolean force) {
		return dataSeederService.seed(orders, force);
	}

	@GetMapping("/counts")
	public TableCountResponse counts() {
		return dataSeederService.counts();
	}

	@DeleteMapping("/all")
	public TableCountResponse clear() {
		dataSeederService.clearAll();
		return dataSeederService.counts();
	}
}
