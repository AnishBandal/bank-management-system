package banking_transaction_management_system.dto;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record TransferRequest(
		@NotNull(message = "Source account ID is required.")
		UUID sourceAccountId,
		@NotNull(message = "Destination account ID is required.")
		UUID destinationAccountId,
		@NotNull(message = "Amount is required.")
		@DecimalMin(value = "0.00", inclusive = false, message = "Amount must be greater than zero.")
		@Digits(integer = 17, fraction = 2,
				message = "Amount must fit NUMERIC(19,2) and have at most two decimal places.")
		BigDecimal amount,
		@Size(max = 255, message = "Description must not exceed 255 characters.")
		String description,
		@NotBlank(message = "Idempotency key is required.")
		@Size(max = 100, message = "Idempotency key must not exceed 100 characters.")
		String idempotencyKey) {
}
