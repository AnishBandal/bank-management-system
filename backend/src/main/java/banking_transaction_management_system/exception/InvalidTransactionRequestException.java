package banking_transaction_management_system.exception;

public class InvalidTransactionRequestException extends RuntimeException {

	public InvalidTransactionRequestException(String message) {
		super(message);
	}
}
