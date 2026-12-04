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
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.TransactionRequest;
import banking_transaction_management_system.dto.TransactionResponse;
import banking_transaction_management_system.dto.TransferRequest;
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
import banking_transaction_management_system.exception.SystemAccountUnavailableException;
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

	public TransactionService(
			AccountRepository accountRepository,
			AppUserRepository appUserRepository,
			BankTransactionRepository transactionRepository,
			LedgerEntryRepository ledgerEntryRepository,
			JdbcTemplate jdbcTemplate,
			EntityManager entityManager) {
		this.accountRepository = accountRepository;
		this.appUserRepository = appUserRepository;
		this.transactionRepository = transactionRepository;
		this.ledgerEntryRepository = ledgerEntryRepository;
		this.jdbcTemplate = jdbcTemplate;
		this.entityManager = entityManager;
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
			return toResponse(transactionRepository.saveAndFlush(transaction));
		}

		if (sourceAccount.getBalance().compareTo(amount) < 0) {
			transaction.markRejected(
					"INSUFFICIENT_FUNDS",
					"The source account does not have sufficient funds.");
			return toResponse(transactionRepository.saveAndFlush(transaction));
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
		return toResponse(transactionRepository.saveAndFlush(transaction));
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

		Account customerAccount = accountRepository
				.findCustomerAccountByIdForUpdate(request.accountId(), AccountType.SYSTEM)
				.orElseThrow(() -> new AccountNotFoundException(request.accountId()));
		if (!customerAccount.getCustomer().getId().equals(user.getCustomer().getId())) {
			throw new AccountNotFoundException(request.accountId());
		}

		Account systemAccount = accountRepository
				.findFirstByAccountTypeAndCurrencyOrderByIdAsc(
						AccountType.SYSTEM, customerAccount.getCurrency())
				.orElseThrow(() ->
						new SystemAccountUnavailableException(customerAccount.getCurrency()));
		if (systemAccount.getStatus() != AccountStatus.ACTIVE) {
			throw new SystemAccountUnavailableException(customerAccount.getCurrency());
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
			return toResponse(transactionRepository.saveAndFlush(transaction));
		}

		if (type == TransactionType.WITHDRAWAL
				&& customerAccount.getBalance().compareTo(amount) < 0) {
			transaction.markRejected(
					"INSUFFICIENT_FUNDS",
					"The account does not have sufficient funds.");
			return toResponse(transactionRepository.saveAndFlush(transaction));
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
		return toResponse(transactionRepository.saveAndFlush(transaction));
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
