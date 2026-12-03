package banking_transaction_management_system.dto;

import java.util.List;

public record AccountPageResponse(
		List<AccountResponse> content,
		int page,
		int size,
		long totalElements,
		int totalPages) {
}
