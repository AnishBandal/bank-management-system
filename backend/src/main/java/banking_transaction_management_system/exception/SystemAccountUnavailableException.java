package banking_transaction_management_system.exception;

public class SystemAccountUnavailableException extends RuntimeException {

	public SystemAccountUnavailableException(String currency) {
		super("A SYSTEM account is unavailable for currency " + currency + ".");
	}
}
