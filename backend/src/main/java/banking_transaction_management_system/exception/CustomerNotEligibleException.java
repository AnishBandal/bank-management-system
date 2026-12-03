package banking_transaction_management_system.exception;

public class CustomerNotEligibleException extends RuntimeException {

	public CustomerNotEligibleException() {
		super("Customer is not eligible for online banking registration.");
	}
}
