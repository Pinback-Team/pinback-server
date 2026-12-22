package com.pinback.api.test.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.pinback.shared.dto.ResponseDto;

@RestController
@RequestMapping("/api/v1/test")
public class HealthController {
	@GetMapping("/health")
	public ResponseDto<String> healthCheck() {
		return ResponseDto.ok("OK");
	}
}
