package banking_transaction_management_system.exception;

import java.util.UUID;

public class CustomerNotFoundException extends RuntimeException {

	public CustomerNotFoundException(UUID customerId) {
		super("Customer with id " + customerId + " was not found.");
	}
}
