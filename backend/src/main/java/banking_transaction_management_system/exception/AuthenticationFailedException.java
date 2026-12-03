package banking_transaction_management_system.exception;

public class AuthenticationFailedException extends RuntimeException {

	public AuthenticationFailedException() {
		super("Authentication failed.");
	}
}
