package banking_transaction_management_system.exception;

import java.util.UUID;

public class AccountNotFoundException extends RuntimeException {

	public AccountNotFoundException(UUID accountId) {
		super("Account with id " + accountId + " was not found.");
	}
}
