package banking_transaction_management_system.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.ReverseTransactionRequest;
import banking_transaction_management_system.dto.TransactionRequest;
import banking_transaction_management_system.dto.TransactionResponse;
import banking_transaction_management_system.dto.TransferRequest;
import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.entity.AuditEventType;
import banking_transaction_management_system.entity.AuditOutcome;
import banking_transaction_management_system.entity.Account;
import banking_transaction_management_system.entity.AccountStatus;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.entity.BankTransaction;
import banking_transaction_management_system.entity.LedgerEntry;
import banking_transaction_management_system.entity.LedgerEntrySide;
import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.entity.TransactionType;
import banking_transaction_management_system.exception.AccountNotFoundException;
import banking_transaction_management_system.exception.IdempotencyKeyReuseException;
import banking_transaction_management_system.exception.InvalidTransactionRequestException;
import banking_transaction_management_system.exception.InvalidTransactionStateException;
import banking_transaction_management_system.exception.SystemAccountUnavailableException;
import banking_transaction_management_system.exception.TransactionNotFoundException;
import banking_transaction_management_system.repository.AccountRepository;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.repository.BankTransactionRepository;
import banking_transaction_management_system.repository.LedgerEntryRepository;

@Service
public class TransactionService {

	private final AccountRepository accountRepository;
	private final AppUserRepository appUserRepository;
	private final BankTransactionRepository transactionRepository;
	private final LedgerEntryRepository ledgerEntryRepository;
	private final JdbcTemplate jdbcTemplate;
	private final EntityManager entityManager;
	private final AuditService auditService;

	public TransactionService(
			AccountRepository accountRepository,
			AppUserRepository appUserRepository,
			BankTransactionRepository transactionRepository,
			LedgerEntryRepository ledgerEntryRepository,
			JdbcTemplate jdbcTemplate,
			EntityManager entityManager,
			AuditService auditService) {
		this.accountRepository = accountRepository;
		this.appUserRepository = appUserRepository;
		this.transactionRepository = transactionRepository;
		this.ledgerEntryRepository = ledgerEntryRepository;
		this.jdbcTemplate = jdbcTemplate;
		this.entityManager = entityManager;
		this.auditService = auditService;
	}

	@Transactional
	public TransactionResponse deposit(UUID userId, TransactionRequest request) {
		return process(userId, request, TransactionType.DEPOSIT);
	}

	@Transactional
	public TransactionResponse withdraw(UUID userId, TransactionRequest request) {
		return process(userId, request, TransactionType.WITHDRAWAL);
	}

	@Transactional
	public TransactionResponse transfer(UUID userId, TransferRequest request) {
		BigDecimal amount = validateAndNormalizeTransferRequest(request);
		String idempotencyKey = request.idempotencyKey().trim();
		String requestHash = transferRequestHash(userId, request, amount);
		AppUser user = requireCustomerUser(userId);

		lockIdempotencyKey(userId, idempotencyKey);
		var existing = transactionRepository
				.findByInitiatedByUser_IdAndIdempotencyKey(userId, idempotencyKey);
		if (existing.isPresent()) {
			BankTransaction transaction = existing.get();
			if (!transaction.getRequestHash().equals(requestHash)) {
				throw new IdempotencyKeyReuseException();
			}
			return toResponse(transaction);
		}

		List<Account> accounts = lockTransferAccounts(
				request.sourceAccountId(), request.destinationAccountId());
		Account sourceAccount = accounts.get(0).getId().equals(request.sourceAccountId())
				? accounts.get(0) : accounts.get(1);
		Account destinationAccount = accounts.get(0).getId().equals(request.destinationAccountId())
				? accounts.get(0) : accounts.get(1);
		UUID customerId = user.getCustomer().getId();
		if (!sourceAccount.getCustomer().getId().equals(customerId)) {
			throw new AccountNotFoundException(request.sourceAccountId());
		}
		if (!destinationAccount.getCustomer().getId().equals(customerId)) {
			throw new AccountNotFoundException(request.destinationAccountId());
		}
		if (!sourceAccount.getCurrency().equals(destinationAccount.getCurrency())) {
			throw new InvalidTransactionRequestException(
					"Transfer accounts must use the same currency.");
		}

		BankTransaction transaction = transactionRepository.saveAndFlush(
				new BankTransaction(
						TransactionType.TRANSFER,
						amount,
						sourceAccount.getCurrency(),
						sourceAccount,
						destinationAccount,
						request.description(),
						user,
						idempotencyKey,
						requestHash));

		if (sourceAccount.getStatus() != AccountStatus.ACTIVE
				|| destinationAccount.getStatus() != AccountStatus.ACTIVE) {
			transaction.markRejected(
					"ACCOUNT_NOT_ACTIVE",
					"Transfers require both accounts to be ACTIVE.");
			return saveFinalTransaction(transaction, userId, "ACCOUNT_NOT_ACTIVE");
		}

		if (sourceAccount.getBalance().compareTo(amount) < 0) {
			transaction.markRejected(
					"INSUFFICIENT_FUNDS",
					"The source account does not have sufficient funds.");
			return saveFinalTransaction(transaction, userId, "INSUFFICIENT_FUNDS");
		}

		sourceAccount.applyBalanceChange(amount.negate());
		destinationAccount.applyBalanceChange(amount);
		accountRepository.saveAndFlush(sourceAccount);
		accountRepository.saveAndFlush(destinationAccount);
		ledgerEntryRepository.saveAllAndFlush(List.of(
				new LedgerEntry(
						transaction,
						sourceAccount,
						LedgerEntrySide.DEBIT,
						amount,
						sourceAccount.getCurrency(),
						sourceAccount.getBalance()),
				new LedgerEntry(
						transaction,
						destinationAccount,
						LedgerEntrySide.CREDIT,
						amount,
						destinationAccount.getCurrency(),
						destinationAccount.getBalance())));

		transaction.markSuccessful();
		return saveFinalTransaction(transaction, userId, null);
	}

	@Transactional
	public TransactionResponse reverse(
			UUID userId,
			UUID transactionId,
			ReverseTransactionRequest request) {
		validateReversalRequest(transactionId, request);
		String idempotencyKey = request.idempotencyKey().trim();
		String requestHash = reversalRequestHash(userId, transactionId, request);
		AppUser user = requireCustomerUser(userId);

		lockIdempotencyKey(userId, idempotencyKey);
		var existing = transactionRepository
				.findByInitiatedByUser_IdAndIdempotencyKey(userId, idempotencyKey);
		if (existing.isPresent()) {
			BankTransaction transaction = existing.get();
			if (!transaction.getRequestHash().equals(requestHash)) {
				throw new IdempotencyKeyReuseException();
			}
			return toResponse(transaction);
		}

		BankTransaction original = transactionRepository.findByIdForUpdate(transactionId)
				.orElseThrow(TransactionNotFoundException::new);
		List<Account> lockedAccounts = lockTransactionAccounts(original);
		Account originalSource = lockedAccounts.get(0).getId()
				.equals(original.getSourceAccount().getId())
						? lockedAccounts.get(0) : lockedAccounts.get(1);
		Account originalDestination = lockedAccounts.get(0).getId()
				.equals(original.getDestinationAccount().getId())
						? lockedAccounts.get(0) : lockedAccounts.get(1);

		UUID customerId = user.getCustomer().getId();
		if (!isOwnedCustomerAccount(originalSource, customerId)
				&& !isOwnedCustomerAccount(originalDestination, customerId)) {
			throw new TransactionNotFoundException();
		}
		if ((originalSource.getAccountType() != AccountType.SYSTEM
					&& !isOwnedCustomerAccount(originalSource, customerId))
				|| (originalDestination.getAccountType() != AccountType.SYSTEM
					&& !isOwnedCustomerAccount(originalDestination, customerId))) {
			throw new TransactionNotFoundException();
		}
		if (original.getType() == TransactionType.REVERSAL
				|| original.getReversesTransactionId() != null) {
			throw new InvalidTransactionStateException(
					"Reversal transactions cannot be reversed.");
		}
		if (original.getStatus() != TransactionStatus.SUCCESS) {
			throw new InvalidTransactionStateException(
					"Only successful transactions can be reversed.");
		}
		if (transactionRepository.existsByReversesTransactionIdAndStatus(
				original.getId(), TransactionStatus.SUCCESS)) {
			throw new InvalidTransactionStateException(
					"Transaction has already been reversed.");
		}
		if (!original.getCurrency().equals(originalSource.getCurrency())
				|| !original.getCurrency().equals(originalDestination.getCurrency())
				|| (originalSource.getAccountType() == AccountType.SYSTEM
						&& originalDestination.getAccountType() == AccountType.SYSTEM)) {
			throw new InvalidTransactionStateException(
					"Transaction accounts are not eligible for reversal.");
		}

		BankTransaction reversal;
		try {
			reversal = transactionRepository.saveAndFlush(new BankTransaction(
					TransactionType.REVERSAL,
					original.getAmount(),
					original.getCurrency(),
					originalDestination,
					originalSource,
					request.description(),
					user,
					idempotencyKey,
					requestHash,
					original.getId()));
		} catch (DataIntegrityViolationException exception) {
			if (isActiveReversalConstraintViolation(exception)) {
				throw new InvalidTransactionStateException(
						"Transaction has already been reversed.");
			}
			throw exception;
		}

		if (originalSource.getStatus() != AccountStatus.ACTIVE
				|| originalDestination.getStatus() != AccountStatus.ACTIVE) {
			reversal.markRejected(
					"ACCOUNT_NOT_ACTIVE",
					"Reversals require all involved accounts to be ACTIVE.");
			return saveFinalTransaction(reversal, userId, "ACCOUNT_NOT_ACTIVE");
		}
		if (originalDestination.getAccountType() != AccountType.SYSTEM
				&& originalDestination.getBalance().compareTo(original.getAmount()) < 0) {
			reversal.markRejected(
					"INSUFFICIENT_FUNDS",
					"The original destination account does not have sufficient funds.");
			return saveFinalTransaction(reversal, userId, "INSUFFICIENT_FUNDS");
		}

		originalDestination.applyBalanceChange(original.getAmount().negate());
		originalSource.applyBalanceChange(original.getAmount());
		accountRepository.saveAndFlush(originalDestination);
		accountRepository.saveAndFlush(originalSource);
		ledgerEntryRepository.saveAllAndFlush(List.of(
				new LedgerEntry(
						reversal,
						originalDestination,
						LedgerEntrySide.DEBIT,
						original.getAmount(),
						original.getCurrency(),
						originalDestination.getBalance()),
				new LedgerEntry(
						reversal,
						originalSource,
						LedgerEntrySide.CREDIT,
						original.getAmount(),
						original.getCurrency(),
						originalSource.getBalance())));

		reversal.markSuccessful();
		return saveFinalTransaction(reversal, userId, null);
	}

	private TransactionResponse process(
			UUID userId,
			TransactionRequest request,
			TransactionType type) {
		BigDecimal amount = validateAndNormalizeRequest(request);
		String idempotencyKey = request.idempotencyKey().trim();
		String requestHash = requestHash(userId, request, amount, type);
		AppUser user = requireCustomerUser(userId);

		lockIdempotencyKey(userId, idempotencyKey);
		var existing = transactionRepository
				.findByInitiatedByUser_IdAndIdempotencyKey(userId, idempotencyKey);
		if (existing.isPresent()) {
			BankTransaction transaction = existing.get();
			if (!transaction.getRequestHash().equals(requestHash)) {
				throw new IdempotencyKeyReuseException();
			}
			return toResponse(transaction);
		}

		Account accountCandidate = accountRepository
				.findCustomerAccountById(request.accountId(), AccountType.SYSTEM)
				.orElseThrow(() -> new AccountNotFoundException(request.accountId()));
		if (!accountCandidate.getCustomer().getId().equals(user.getCustomer().getId())) {
			throw new AccountNotFoundException(request.accountId());
		}

		UUID systemAccountId = accountRepository.findSystemAccountIdsByCurrency(
						AccountType.SYSTEM,
						accountCandidate.getCurrency(),
						PageRequest.of(0, 1))
				.stream()
				.findFirst()
				.orElseThrow(() ->
						new SystemAccountUnavailableException(accountCandidate.getCurrency()));
		List<Account> lockedAccounts = lockAccountsById(
				accountCandidate.getId(), systemAccountId);
		Account customerAccount = lockedAccounts.get(0).getId()
				.equals(accountCandidate.getId())
						? lockedAccounts.get(0) : lockedAccounts.get(1);
		Account systemAccount = lockedAccounts.get(0).getId().equals(systemAccountId)
				? lockedAccounts.get(0) : lockedAccounts.get(1);
		if (systemAccount.getStatus() != AccountStatus.ACTIVE) {
			throw new SystemAccountUnavailableException(customerAccount.getCurrency());
		}
		if (!customerAccount.getCustomer().getId().equals(user.getCustomer().getId())) {
			throw new AccountNotFoundException(request.accountId());
		}

		Account sourceAccount = type == TransactionType.DEPOSIT
				? systemAccount
				: customerAccount;
		Account destinationAccount = type == TransactionType.DEPOSIT
				? customerAccount
				: systemAccount;
		BankTransaction transaction = transactionRepository.saveAndFlush(
				new BankTransaction(
						type,
						amount,
						customerAccount.getCurrency(),
						sourceAccount,
						destinationAccount,
						request.description(),
						user,
						idempotencyKey,
						requestHash));

		if (customerAccount.getStatus() != AccountStatus.ACTIVE) {
			transaction.markRejected(
					"ACCOUNT_NOT_ACTIVE",
					"Transactions require an ACTIVE customer account.");
			return saveFinalTransaction(transaction, userId, "ACCOUNT_NOT_ACTIVE");
		}

		if (type == TransactionType.WITHDRAWAL
				&& customerAccount.getBalance().compareTo(amount) < 0) {
			transaction.markRejected(
					"INSUFFICIENT_FUNDS",
					"The account does not have sufficient funds.");
			return saveFinalTransaction(transaction, userId, "INSUFFICIENT_FUNDS");
		}

		if (type == TransactionType.DEPOSIT) {
			systemAccount.applyBalanceChange(amount.negate());
			customerAccount.applyBalanceChange(amount);
		} else {
			customerAccount.applyBalanceChange(amount.negate());
			systemAccount.applyBalanceChange(amount);
		}

		accountRepository.saveAndFlush(customerAccount);
		accountRepository.saveAndFlush(systemAccount);
		ledgerEntryRepository.saveAllAndFlush(List.of(
				new LedgerEntry(
						transaction,
						sourceAccount,
						LedgerEntrySide.DEBIT,
						amount,
						customerAccount.getCurrency(),
						sourceAccount.getBalance()),
				new LedgerEntry(
						transaction,
						destinationAccount,
						LedgerEntrySide.CREDIT,
						amount,
						customerAccount.getCurrency(),
						destinationAccount.getBalance())));

		transaction.markSuccessful();
		return saveFinalTransaction(transaction, userId, null);
	}

	private TransactionResponse saveFinalTransaction(
			BankTransaction transaction,
			UUID actorUserId,
			String failureCode) {
		BankTransaction savedTransaction = transactionRepository.saveAndFlush(transaction);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("amount", savedTransaction.getAmount().toPlainString());
		details.put("currency", savedTransaction.getCurrency());
		details.put("transactionType", savedTransaction.getType().name());
		if (failureCode != null) {
			details.put("failureCode", failureCode);
		}
		if (savedTransaction.getReversesTransactionId() != null) {
			details.put(
					"originalTransactionId",
					savedTransaction.getReversesTransactionId().toString());
		}
		AuditEventType eventType = failureCode == null
				? switch (savedTransaction.getType()) {
					case DEPOSIT -> AuditEventType.DEPOSIT_SUCCESS;
					case WITHDRAWAL -> AuditEventType.WITHDRAWAL_SUCCESS;
					case TRANSFER -> AuditEventType.TRANSFER_SUCCESS;
					case REVERSAL -> AuditEventType.REVERSAL_SUCCESS;
				}
				: AuditEventType.TRANSACTION_REJECTED;
		auditService.record(
				actorUserId,
				eventType,
				AuditEntityType.TRANSACTION,
				savedTransaction.getId(),
				failureCode == null ? AuditOutcome.SUCCESS : AuditOutcome.REJECTED,
				failureCode,
				details);
		return toResponse(savedTransaction);
	}

	private AppUser requireCustomerUser(UUID userId) {
		AppUser user = appUserRepository.findWithRolesAndCustomerById(userId)
				.filter(AppUser::isActiveCustomer)
				.filter(currentUser -> !currentUser.isLockedAt(
						OffsetDateTime.now(ZoneOffset.UTC)))
				.orElseThrow(() ->
						new AccessDeniedException("An active authenticated customer is required."));

		boolean hasCustomerRole = user.getRoles().stream()
				.anyMatch(role -> role.getCode().equals("CUSTOMER"));
		boolean hasAdminRole = user.getRoles().stream()
				.anyMatch(role -> role.getCode().equals("ADMIN"));
		if (!hasCustomerRole || hasAdminRole || user.getCustomer() == null) {
			throw new AccessDeniedException("Only CUSTOMER users can initiate transactions.");
		}
		return user;
	}

	private BigDecimal validateAndNormalizeRequest(TransactionRequest request) {
		if (request == null || request.accountId() == null) {
			throw new InvalidTransactionRequestException(
					"Transaction request contains an invalid value.");
		}
		return validateAndNormalizeValues(
				request.amount(), request.idempotencyKey(), request.description());
	}

	private BigDecimal validateAndNormalizeTransferRequest(TransferRequest request) {
		if (request == null
				|| request.sourceAccountId() == null
				|| request.destinationAccountId() == null
				|| request.sourceAccountId().equals(request.destinationAccountId())) {
			throw new InvalidTransactionRequestException(
					"Transfer requires two different accounts.");
		}
		return validateAndNormalizeValues(
				request.amount(), request.idempotencyKey(), request.description());
	}

	private void validateReversalRequest(
			UUID transactionId,
			ReverseTransactionRequest request) {
		if (transactionId == null
				|| request == null
				|| request.idempotencyKey() == null
				|| request.idempotencyKey().isBlank()
				|| request.idempotencyKey().trim().length() > 100
				|| (request.description() != null && request.description().length() > 255)) {
			throw new InvalidTransactionRequestException(
					"Reversal request contains an invalid value.");
		}
	}

	private BigDecimal validateAndNormalizeValues(
			BigDecimal amount,
			String idempotencyKey,
			String description) {
		if (amount == null
				|| amount.signum() <= 0
				|| amount.scale() > 2
				|| idempotencyKey == null
				|| idempotencyKey.isBlank()
				|| idempotencyKey.trim().length() > 100
				|| (description != null && description.length() > 255)) {
			throw new InvalidTransactionRequestException(
					"Transaction request contains an invalid value.");
		}
		try {
			BigDecimal normalized = amount.setScale(2, RoundingMode.UNNECESSARY);
			if (normalized.precision() - normalized.scale() > 17) {
				throw new InvalidTransactionRequestException(
						"Amount exceeds the supported NUMERIC(19,2) range.");
			}
			return normalized;
		} catch (ArithmeticException exception) {
			throw new InvalidTransactionRequestException(
					"Amount must have at most two decimal places.");
		}
	}

	private String requestHash(
			UUID userId,
			TransactionRequest request,
			BigDecimal amount,
			TransactionType type) {
		String description = request.description();
		String descriptionPart = description == null
				? "-1:"
				: description.length() + ":" + description;
		String canonicalRequest = userId + "\n"
				+ type.name() + "\n"
				+ request.accountId() + "\n"
				+ amount.toPlainString() + "\n"
				+ descriptionPart;
		return HexFormat.of().formatHex(sha256(canonicalRequest));
	}

	private String transferRequestHash(
			UUID userId,
			TransferRequest request,
			BigDecimal amount) {
		String description = request.description();
		String descriptionPart = description == null
				? "-1:"
				: description.length() + ":" + description;
		String canonicalRequest = userId + "\n"
				+ TransactionType.TRANSFER.name() + "\n"
				+ request.sourceAccountId() + "\n"
				+ request.destinationAccountId() + "\n"
				+ amount.toPlainString() + "\n"
				+ descriptionPart;
		return HexFormat.of().formatHex(sha256(canonicalRequest));
	}

	private String reversalRequestHash(
			UUID userId,
			UUID transactionId,
			ReverseTransactionRequest request) {
		String description = request.description();
		String descriptionPart = description == null
				? "-1:"
				: description.length() + ":" + description;
		String canonicalRequest = userId + "\n"
				+ TransactionType.REVERSAL.name() + "\n"
				+ transactionId + "\n"
				+ descriptionPart;
		return HexFormat.of().formatHex(sha256(canonicalRequest));
	}

	private List<Account> lockTransactionAccounts(BankTransaction transaction) {
		return lockAccountsById(
				transaction.getSourceAccount().getId(),
				transaction.getDestinationAccount().getId());
	}

	private List<Account> lockAccountsById(UUID firstAccountId, UUID secondAccountId) {
		List<UUID> orderedIds = List.of(firstAccountId, secondAccountId)
				.stream()
				.sorted()
				.toList();
		Account first = accountRepository.findAccountByIdForUpdate(orderedIds.get(0))
				.orElseThrow(() -> new InvalidTransactionStateException(
						"An account is no longer available."));
		Account second = accountRepository.findAccountByIdForUpdate(orderedIds.get(1))
				.orElseThrow(() -> new InvalidTransactionStateException(
						"An account is no longer available."));
		entityManager.refresh(first, LockModeType.PESSIMISTIC_WRITE);
		entityManager.refresh(second, LockModeType.PESSIMISTIC_WRITE);
		return List.of(first, second);
	}

	private boolean isOwnedCustomerAccount(Account account, UUID customerId) {
		return account.getAccountType() != AccountType.SYSTEM
				&& account.getCustomer() != null
				&& account.getCustomer().getId().equals(customerId);
	}

	private boolean isActiveReversalConstraintViolation(Throwable exception) {
		for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintViolationException violation
					&& "uq_transactions_active_reversal".equals(violation.getConstraintName())) {
				return true;
			}
			if (cause.getMessage() != null
					&& cause.getMessage().contains("uq_transactions_active_reversal")) {
				return true;
			}
		}
		return false;
	}

	private List<Account> lockTransferAccounts(UUID sourceAccountId, UUID destinationAccountId) {
		List<UUID> orderedIds = List.of(sourceAccountId, destinationAccountId)
				.stream()
				.sorted()
				.toList();
		Account first = accountRepository
				.findCustomerAccountByIdForUpdate(orderedIds.get(0), AccountType.SYSTEM)
				.orElseThrow(() -> new AccountNotFoundException(orderedIds.get(0)));
		Account second = accountRepository
				.findCustomerAccountByIdForUpdate(orderedIds.get(1), AccountType.SYSTEM)
				.orElseThrow(() -> new AccountNotFoundException(orderedIds.get(1)));
		return List.of(first, second);
	}

	private void lockIdempotencyKey(UUID userId, String idempotencyKey) {
		byte[] keyHash = sha256(userId + "\n" + idempotencyKey);
		long advisoryLockId = ByteBuffer.wrap(keyHash).getLong();
		jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {
			try (PreparedStatement statement =
					connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
				statement.setLong(1, advisoryLockId);
				statement.execute();
			} catch (SQLException exception) {
				throw new IllegalStateException("Could not acquire the transaction lock.", exception);
			}
			return null;
		});
	}

	private byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256")
					.digest(value.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable.", exception);
		}
	}

	private TransactionResponse toResponse(BankTransaction transaction) {
		entityManager.refresh(transaction);
		return new TransactionResponse(
				transaction.getId(),
				transaction.getReferenceNumber(),
				transaction.getType(),
				transaction.getStatus(),
				transaction.getAmount(),
				transaction.getCurrency(),
				transaction.getSourceAccount().getId(),
				transaction.getDestinationAccount().getId(),
				transaction.getDescription(),
				transaction.getIdempotencyKey(),
				transaction.getFailureCode(),
				transaction.getFailureReason(),
				transaction.getCreatedAt(),
				transaction.getCompletedAt());
	}
}
