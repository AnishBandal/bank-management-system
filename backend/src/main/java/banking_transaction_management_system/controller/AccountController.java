package banking_transaction_management_system.controller;

import java.net.URI;
import java.security.Principal;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import banking_transaction_management_system.dto.AccountPageResponse;
import banking_transaction_management_system.dto.AccountResponse;
import banking_transaction_management_system.dto.CreateAccountRequest;
import banking_transaction_management_system.entity.AccountStatus;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.service.AccountService;

@RestController
@RequestMapping("/api")
public class AccountController {

	private final AccountService accountService;

	public AccountController(AccountService accountService) {
		this.accountService = accountService;
	}

	@PostMapping("/accounts")
	public ResponseEntity<AccountResponse> createAccount(
			Principal principal,
			@Valid @RequestBody CreateAccountRequest request) {
		AccountResponse account = accountService.createAccount(userId(principal), request);
		return ResponseEntity.created(URI.create("/api/accounts/" + account.id()))
				.body(account);
	}

	@GetMapping("/accounts")
	public AccountPageResponse getAccounts(
			Principal principal,
			@RequestParam(required = false) UUID customerId,
			@RequestParam(required = false) AccountType accountType,
			@RequestParam(required = false) AccountStatus status,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		return toPageResponse(accountService.getAccounts(
				userId(principal), customerId, accountType, status, page, size));
	}

	@GetMapping("/customers/{customerId}/accounts")
	public AccountPageResponse getCustomerAccounts(
			Principal principal,
			@PathVariable UUID customerId,
			@RequestParam(required = false) AccountType accountType,
			@RequestParam(required = false) AccountStatus status,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		return toPageResponse(accountService.getCustomerAccounts(
				userId(principal), customerId, accountType, status, page, size));
	}

	@GetMapping("/accounts/{accountId}")
	public AccountResponse getAccount(
			Principal principal,
			@PathVariable UUID accountId) {
		return accountService.getAccount(userId(principal), accountId);
	}

	@PatchMapping("/accounts/{accountId}/freeze")
	public AccountResponse freezeAccount(
			Principal principal,
			@PathVariable UUID accountId) {
		return accountService.freezeAccount(userId(principal), accountId);
	}

	@PatchMapping("/accounts/{accountId}/activate")
	public AccountResponse activateAccount(
			Principal principal,
			@PathVariable UUID accountId) {
		return accountService.activateAccount(userId(principal), accountId);
	}

	@PatchMapping("/accounts/{accountId}/close")
	public AccountResponse closeAccount(
			Principal principal,
			@PathVariable UUID accountId) {
		return accountService.closeAccount(userId(principal), accountId);
	}

	private UUID userId(Principal principal) {
		return UUID.fromString(principal.getName());
	}

	private AccountPageResponse toPageResponse(Page<AccountResponse> accounts) {
		return new AccountPageResponse(
				accounts.getContent(),
				accounts.getNumber(),
				accounts.getSize(),
				accounts.getTotalElements(),
				accounts.getTotalPages());
	}
}
