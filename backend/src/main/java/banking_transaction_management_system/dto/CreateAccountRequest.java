package banking_transaction_management_system.dto;

import java.util.UUID;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import banking_transaction_management_system.entity.AccountType;

public record CreateAccountRequest(
		@NotNull(message = "Customer ID is required.")
		UUID customerId,
		@NotNull(message = "Account type is required.")
		AccountType accountType,
		@NotNull(message = "Currency is required.")
		@Pattern(regexp = "[A-Z]{3}", message = "Currency must be a three-letter uppercase code.")
		String currency) {

	@AssertTrue(message = "Only SAVINGS and CURRENT accounts can be created for customers.")
	public boolean isSupportedCustomerAccountType() {
		return accountType == null
				|| accountType == AccountType.SAVINGS
				|| accountType == AccountType.CURRENT;
	}
}
