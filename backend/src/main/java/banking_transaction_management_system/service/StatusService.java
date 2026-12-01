package banking_transaction_management_system.service;

import org.springframework.stereotype.Service;

import banking_transaction_management_system.dto.StatusResponse;

@Service
public class StatusService {

	public StatusResponse getStatus() {
		return new StatusResponse("UP", "Banking Transaction Management System is running.");
	}
}
