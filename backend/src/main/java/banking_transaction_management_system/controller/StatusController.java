package banking_transaction_management_system.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import banking_transaction_management_system.dto.StatusResponse;
import banking_transaction_management_system.service.StatusService;

@RestController
public class StatusController {

	private final StatusService statusService;

	public StatusController(StatusService statusService) {
		this.statusService = statusService;
	}

	@GetMapping("/api/status")
	public StatusResponse getStatus() {
		return statusService.getStatus();
	}
}
