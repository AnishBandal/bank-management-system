package banking_transaction_management_system.controller;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import banking_transaction_management_system.dto.TransactionDetailsResponse;
import banking_transaction_management_system.dto.TransactionHistoryItem;
import banking_transaction_management_system.dto.TransactionHistoryPageResponse;
import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.entity.TransactionType;
import banking_transaction_management_system.service.TransactionHistoryService;

@RestController
@RequestMapping("/api")
public class TransactionQueryController {

	private final TransactionHistoryService transactionHistoryService;

	public TransactionQueryController(TransactionHistoryService transactionHistoryService) {
		this.transactionHistoryService = transactionHistoryService;
	}

	@GetMapping("/accounts/{accountId}/transactions")
	public TransactionHistoryPageResponse getAccountHistory(
			Principal principal,
			@PathVariable UUID accountId,
			@RequestParam(required = false) LocalDate fromDate,
			@RequestParam(required = false) LocalDate toDate,
			@RequestParam(required = false) TransactionType type,
			@RequestParam(required = false) TransactionStatus status,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		Page<TransactionHistoryItem> history = transactionHistoryService.getAccountHistory(
				userId(principal), accountId, fromDate, toDate, type, status, page, size);
		return new TransactionHistoryPageResponse(
				history.getContent(),
				history.getNumber(),
				history.getSize(),
				history.getTotalElements(),
				history.getTotalPages());
	}

	@GetMapping("/transactions/{transactionId}")
	public TransactionDetailsResponse getTransactionDetails(
			Principal principal,
			@PathVariable UUID transactionId) {
		return transactionHistoryService.getTransactionDetails(
				userId(principal), transactionId);
	}

	@GetMapping("/accounts/{accountId}/statement")
	public ResponseEntity<byte[]> getAccountStatement(
			Principal principal,
			@PathVariable UUID accountId,
			@RequestParam(required = false) LocalDate fromDate,
			@RequestParam(required = false) LocalDate toDate) {
		byte[] statement = transactionHistoryService.getAccountStatement(
				userId(principal), accountId, fromDate, toDate);
		return ResponseEntity.ok()
				.contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
				.header(HttpHeaders.CONTENT_DISPOSITION,
						"attachment; filename=\"account-statement-" + accountId + ".csv\"")
				.body(statement);
	}

	private UUID userId(Principal principal) {
		return UUID.fromString(principal.getName());
	}
}
