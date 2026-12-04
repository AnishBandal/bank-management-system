package banking_transaction_management_system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReverseTransactionRequest(
		@Size(max = 255, message = "Description must not exceed 255 characters.")
		String description,
		@NotBlank(message = "Idempotency key is required.")
		@Size(max = 100, message = "Idempotency key must not exceed 100 characters.")
		String idempotencyKey) {
}
