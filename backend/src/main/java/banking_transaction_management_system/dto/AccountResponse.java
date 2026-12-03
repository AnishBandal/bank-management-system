package banking_transaction_management_system.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import banking_transaction_management_system.entity.AccountStatus;
import banking_transaction_management_system.entity.AccountType;

public record AccountResponse(
		UUID id,
		String accountNumber,
		UUID customerId,
		AccountType accountType,
		String currency,
		AccountStatus status,
		BigDecimal balance,
		LocalDate openedOn,
		OffsetDateTime closedAt,
		OffsetDateTime createdAt,
		OffsetDateTime updatedAt) {
}
