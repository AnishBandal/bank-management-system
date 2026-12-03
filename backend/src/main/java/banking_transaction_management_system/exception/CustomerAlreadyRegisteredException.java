package banking_transaction_management_system.exception;

public class CustomerAlreadyRegisteredException extends RuntimeException {

	public CustomerAlreadyRegisteredException() {
		super("This customer is already registered for online banking.");
	}
}
