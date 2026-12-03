package banking_transaction_management_system.exception;

public class InvalidTransactionStateException extends RuntimeException {

	public InvalidTransactionStateException(String message) {
		super(message);
	}
}
