package banking_transaction_management_system.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import banking_transaction_management_system.dto.StatusResponse;

class StatusServiceTest {

	private final StatusService statusService = new StatusService();

	@Test
	void getStatusReturnsExpectedSystemStatus() {
		StatusResponse response = statusService.getStatus();

		assertEquals("UP", response.status());
		assertEquals("Banking Transaction Management System is running.", response.message());
	}
}
