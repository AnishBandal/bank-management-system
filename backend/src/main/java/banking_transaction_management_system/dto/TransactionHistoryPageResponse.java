package banking_transaction_management_system.dto;

import java.util.List;

public record TransactionHistoryPageResponse(
		List<TransactionHistoryItem> content,
		int page,
		int size,
		long totalElements,
		int totalPages) {
}
