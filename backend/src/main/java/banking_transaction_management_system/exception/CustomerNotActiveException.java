package banking_transaction_management_system.exception;

public class CustomerNotActiveException extends RuntimeException {

	public CustomerNotActiveException() {
		super("Accounts can be opened only for ACTIVE customers.");
	}
}
