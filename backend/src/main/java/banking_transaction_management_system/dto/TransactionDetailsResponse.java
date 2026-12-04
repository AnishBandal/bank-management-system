package banking_transaction_management_system.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.entity.TransactionType;

public record TransactionDetailsResponse(
		UUID transactionId,
		TransactionType type,
		TransactionStatus status,
		BigDecimal amount,
		String currency,
		UUID sourceAccountId,
		UUID destinationAccountId,
		String description,
		OffsetDateTime createdAt,
		OffsetDateTime updatedAt) {
}
