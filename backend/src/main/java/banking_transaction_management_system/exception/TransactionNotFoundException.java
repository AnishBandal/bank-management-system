package banking_transaction_management_system.exception;

public class TransactionNotFoundException extends RuntimeException {

	public TransactionNotFoundException() {
		super("Transaction was not found.");
	}
}
