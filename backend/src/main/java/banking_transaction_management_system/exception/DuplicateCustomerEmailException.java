package banking_transaction_management_system.exception;

public class DuplicateCustomerEmailException extends RuntimeException {

	public DuplicateCustomerEmailException() {
		super("A customer with this email already exists.");
	}
}
