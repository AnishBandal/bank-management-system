package banking_transaction_management_system.exception;

public class AccountNumberAllocationException extends RuntimeException {

	public AccountNumberAllocationException() {
		super("A unique account number could not be allocated. Please retry.");
	}
}
