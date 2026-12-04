package banking_transaction_management_system.service;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.AccountResponse;
import banking_transaction_management_system.dto.CreateAccountRequest;
import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.entity.AuditEventType;
import banking_transaction_management_system.entity.AuditOutcome;
import banking_transaction_management_system.entity.Account;
import banking_transaction_management_system.entity.AccountStatus;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.entity.Customer;
import banking_transaction_management_system.entity.CustomerStatus;
import banking_transaction_management_system.exception.AccountNotFoundException;
import banking_transaction_management_system.exception.AccountNumberAllocationException;
import banking_transaction_management_system.exception.CustomerNotActiveException;
import banking_transaction_management_system.exception.CustomerNotFoundException;
import banking_transaction_management_system.exception.InvalidAccountRequestException;
import banking_transaction_management_system.repository.AccountRepository;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.repository.CustomerRepository;

@Service
public class AccountService {

	private static final int MAX_PAGE_SIZE = 100;
	private static final int ACCOUNT_NUMBER_ATTEMPTS = 10;
	private static final long MIN_ACCOUNT_NUMBER = 1_000_000_000_000_000L;
	private static final long ACCOUNT_NUMBER_BOUND = 10_000_000_000_000_000L;
	private static final String ACCOUNT_NUMBER_UNIQUE_CONSTRAINT =
			"uq_accounts_account_number";

	private final AccountRepository accountRepository;
	private final CustomerRepository customerRepository;
	private final AppUserRepository appUserRepository;
	private final AuditService auditService;
	private final SecureRandom secureRandom = new SecureRandom();

	public AccountService(
			AccountRepository accountRepository,
			CustomerRepository customerRepository,
			AppUserRepository appUserRepository,
			AuditService auditService) {
		this.accountRepository = accountRepository;
		this.customerRepository = customerRepository;
		this.appUserRepository = appUserRepository;
		this.auditService = auditService;
	}

	@Transactional
	public AccountResponse createAccount(UUID requestingUserId, CreateAccountRequest request) {
		requireAdministrator(requestingUserId);
		validateAccountRequest(request);

		Customer customer = customerRepository.findById(request.customerId())
				.orElseThrow(() -> new CustomerNotFoundException(request.customerId()));
		if (customer.getStatus() != CustomerStatus.ACTIVE) {
			throw new CustomerNotActiveException();
		}

		String accountNumber = generateUniqueAccountNumber();
		Account account = new Account(
				accountNumber, customer, request.accountType(), request.currency());
		try {
			Account savedAccount = accountRepository.saveAndFlush(account);
			auditService.record(
					requestingUserId,
					AuditEventType.ACCOUNT_CREATED,
					AuditEntityType.ACCOUNT,
					savedAccount.getId(),
					AuditOutcome.SUCCESS,
					null,
					Map.of(
							"accountType", savedAccount.getAccountType().name(),
							"currency", savedAccount.getCurrency()));
			return toResponse(savedAccount);
		} catch (DataIntegrityViolationException exception) {
			if (isAccountNumberCollision(exception)) {
				throw new AccountNumberAllocationException();
			}
			throw exception;
		}
	}

	@Transactional(readOnly = true)
	public Page<AccountResponse> getAccounts(
			UUID requestingUserId,
			UUID customerId,
			AccountType accountType,
			AccountStatus status,
			int page,
			int size) {
		requireAdministrator(requestingUserId);
		validateFilters(accountType, page, size);
		PageRequest pageRequest = PageRequest.of(
				page, size, Sort.by("createdAt").descending());
		return accountRepository.findCustomerAccounts(
				customerId, accountType, status, AccountType.SYSTEM, pageRequest)
				.map(this::toResponse);
	}

	@Transactional(readOnly = true)
	public Page<AccountResponse> getCustomerAccounts(
			UUID requestingUserId,
			UUID customerId,
			AccountType accountType,
			AccountStatus status,
			int page,
			int size) {
		AppUser user = requireActiveUser(requestingUserId);
		if (!isAdministrator(user) && !ownsCustomer(user, customerId)) {
			throw new AccessDeniedException("You cannot access another customer's accounts.");
		}
		validateFilters(accountType, page, size);
		PageRequest pageRequest = PageRequest.of(
				page, size, Sort.by("createdAt").descending());
		return accountRepository.findCustomerAccounts(
				customerId, accountType, status, AccountType.SYSTEM, pageRequest)
				.map(this::toResponse);
	}

	@Transactional(readOnly = true)
	public AccountResponse getAccount(UUID requestingUserId, UUID accountId) {
		AppUser user = requireActiveUser(requestingUserId);
		Account account;
		if (isAdministrator(user)) {
			account = accountRepository.findCustomerAccountById(
							accountId, AccountType.SYSTEM)
					.orElseThrow(() -> new AccountNotFoundException(accountId));
		} else if (isCustomer(user)) {
			UUID customerId = user.getCustomer().getId();
			account = accountRepository.findCustomerAccountByIdAndCustomerId(
							accountId, customerId, AccountType.SYSTEM)
					.orElseThrow(() -> new AccountNotFoundException(accountId));
		} else {
			throw new AccessDeniedException("You do not have permission to access accounts.");
		}
		return toResponse(account);
	}

	@Transactional
	public AccountResponse freezeAccount(UUID requestingUserId, UUID accountId) {
		requireAdministrator(requestingUserId);
		Account account = findCustomerAccountForUpdate(accountId);
		AccountStatus previousStatus = account.getStatus();
		account.freeze();
		return saveChangedAccount(
				requestingUserId, account, previousStatus, AuditEventType.ACCOUNT_FROZEN);
	}

	@Transactional
	public AccountResponse activateAccount(UUID requestingUserId, UUID accountId) {
		requireAdministrator(requestingUserId);
		Account account = findCustomerAccountForUpdate(accountId);
		AccountStatus previousStatus = account.getStatus();
		account.activate();
		return saveChangedAccount(
				requestingUserId, account, previousStatus, AuditEventType.ACCOUNT_ACTIVATED);
	}

	@Transactional
	public AccountResponse closeAccount(UUID requestingUserId, UUID accountId) {
		requireAdministrator(requestingUserId);
		Account account = findCustomerAccountForUpdate(accountId);
		AccountStatus previousStatus = account.getStatus();
		account.close();
		return saveChangedAccount(
				requestingUserId, account, previousStatus, AuditEventType.ACCOUNT_CLOSED);
	}

	private AccountResponse saveChangedAccount(
			UUID actorUserId,
			Account account,
			AccountStatus previousStatus,
			AuditEventType eventType) {
		Account savedAccount = accountRepository.saveAndFlush(account);
		auditService.record(
				actorUserId,
				eventType,
				AuditEntityType.ACCOUNT,
				savedAccount.getId(),
				AuditOutcome.SUCCESS,
				null,
				Map.of(
						"fromStatus", previousStatus.name(),
						"toStatus", savedAccount.getStatus().name()));
		return toResponse(savedAccount);
	}

	private Account findCustomerAccountForUpdate(UUID accountId) {
		return accountRepository.findCustomerAccountByIdForUpdate(
						accountId, AccountType.SYSTEM)
				.orElseThrow(() -> new AccountNotFoundException(accountId));
	}

	private AppUser requireActiveUser(UUID userId) {
		AppUser user = appUserRepository.findWithRolesAndCustomerById(userId)
				.filter(AppUser::isActiveCustomer)
				.filter(currentUser -> !currentUser.isLockedAt(
						OffsetDateTime.now(ZoneOffset.UTC)))
				.orElseThrow(() -> new AccessDeniedException(
						"An active authenticated user is required."));
		return user;
	}

	private void requireAdministrator(UUID userId) {
		if (!isAdministrator(requireActiveUser(userId))) {
			throw new AccessDeniedException("Administrator access is required.");
		}
	}

	private boolean isAdministrator(AppUser user) {
		return user.getRoles().stream().anyMatch(role -> role.getCode().equals("ADMIN"));
	}

	private boolean isCustomer(AppUser user) {
		return user.getCustomer() != null
				&& user.getRoles().stream().anyMatch(role -> role.getCode().equals("CUSTOMER"));
	}

	private boolean ownsCustomer(AppUser user, UUID customerId) {
		return isCustomer(user) && user.getCustomer().getId().equals(customerId);
	}

	private void validateAccountRequest(CreateAccountRequest request) {
		if (request.accountType() != AccountType.SAVINGS
				&& request.accountType() != AccountType.CURRENT) {
			throw new InvalidAccountRequestException(
					"Only SAVINGS and CURRENT accounts can be created for customers.");
		}
		if (request.currency() == null || !request.currency().matches("[A-Z]{3}")) {
			throw new InvalidAccountRequestException(
					"Currency must be a three-letter uppercase code.");
		}
	}

	private void validateFilters(AccountType accountType, int page, int size) {
		if (accountType == AccountType.SYSTEM) {
			throw new InvalidAccountRequestException(
					"SYSTEM accounts are not available through customer account APIs.");
		}
		if (page < 0) {
			throw new InvalidAccountRequestException("Page must be zero or greater.");
		}
		if (size < 1 || size > MAX_PAGE_SIZE) {
			throw new InvalidAccountRequestException(
					"Page size must be between 1 and " + MAX_PAGE_SIZE + ".");
		}
	}

	private String generateUniqueAccountNumber() {
		for (int attempt = 0; attempt < ACCOUNT_NUMBER_ATTEMPTS; attempt++) {
			String candidate = Long.toString(
					secureRandom.nextLong(MIN_ACCOUNT_NUMBER, ACCOUNT_NUMBER_BOUND));
			if (!candidate.startsWith("9000")
					&& !accountRepository.existsByAccountNumber(candidate)) {
				return candidate;
			}
		}
		throw new AccountNumberAllocationException();
	}

	private boolean isAccountNumberCollision(Throwable exception) {
		Throwable cause = exception;
		while (cause != null) {
			if (cause instanceof ConstraintViolationException violation) {
				return ACCOUNT_NUMBER_UNIQUE_CONSTRAINT.equals(violation.getConstraintName());
			}
			cause = cause.getCause();
		}
		return false;
	}

	private AccountResponse toResponse(Account account) {
		return new AccountResponse(
				account.getId(),
				account.getAccountNumber(),
				account.getCustomer().getId(),
				account.getAccountType(),
				account.getCurrency(),
				account.getStatus(),
				account.getBalance(),
				account.getOpenedOn(),
				account.getClosedAt(),
				account.getCreatedAt(),
				account.getUpdatedAt());
	}
}
