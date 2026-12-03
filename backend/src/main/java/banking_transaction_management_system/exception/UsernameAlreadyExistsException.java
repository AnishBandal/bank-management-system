package banking_transaction_management_system.exception;

public class UsernameAlreadyExistsException extends RuntimeException {

	public UsernameAlreadyExistsException() {
		super("A user with this username already exists.");
	}
}
