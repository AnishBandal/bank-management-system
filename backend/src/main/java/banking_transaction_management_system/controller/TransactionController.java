package banking_transaction_management_system.controller;

import java.security.Principal;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import banking_transaction_management_system.dto.ReverseTransactionRequest;
import banking_transaction_management_system.dto.TransactionRequest;
import banking_transaction_management_system.dto.TransactionResponse;
import banking_transaction_management_system.dto.TransferRequest;
import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.service.TransactionService;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

	private final TransactionService transactionService;

	public TransactionController(TransactionService transactionService) {
		this.transactionService = transactionService;
	}

	@PostMapping("/deposit")
	public ResponseEntity<TransactionResponse> deposit(
			Principal principal,
			@Valid @RequestBody TransactionRequest request) {
		return transactionResponse(
				transactionService.deposit(userId(principal), request));
	}

	@PostMapping("/withdrawal")
	public ResponseEntity<TransactionResponse> withdraw(
			Principal principal,
			@Valid @RequestBody TransactionRequest request) {
		return transactionResponse(
				transactionService.withdraw(userId(principal), request));
	}

	@PostMapping("/transfer")
	public ResponseEntity<TransactionResponse> transfer(
			Principal principal,
			@Valid @RequestBody TransferRequest request) {
		return transactionResponse(
				transactionService.transfer(userId(principal), request));
	}

	@PostMapping("/{transactionId}/reverse")
	public ResponseEntity<TransactionResponse> reverse(
			Principal principal,
			@PathVariable UUID transactionId,
			@Valid @RequestBody ReverseTransactionRequest request) {
		return transactionResponse(
				transactionService.reverse(userId(principal), transactionId, request));
	}

	private UUID userId(Principal principal) {
		return UUID.fromString(principal.getName());
	}

	private ResponseEntity<TransactionResponse> transactionResponse(
			TransactionResponse transaction) {
		HttpStatusCode status = transaction.status() == TransactionStatus.SUCCESS
				? HttpStatusCode.valueOf(200)
				: HttpStatusCode.valueOf(422);
		return ResponseEntity.status(status).body(transaction);
	}
}
