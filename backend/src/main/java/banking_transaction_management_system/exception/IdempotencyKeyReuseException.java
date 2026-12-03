package banking_transaction_management_system.exception;

public class IdempotencyKeyReuseException extends RuntimeException {

	public IdempotencyKeyReuseException() {
		super("The idempotency key was already used for a different request.");
	}
}
