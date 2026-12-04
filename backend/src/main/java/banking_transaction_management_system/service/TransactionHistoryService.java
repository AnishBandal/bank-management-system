package banking_transaction_management_system.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.TransactionDetailsResponse;
import banking_transaction_management_system.dto.TransactionHistoryItem;
import banking_transaction_management_system.entity.Account;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.entity.TransactionType;
import banking_transaction_management_system.exception.AccountNotFoundException;
import banking_transaction_management_system.exception.InvalidTransactionRequestException;
import banking_transaction_management_system.exception.TransactionNotFoundException;
import banking_transaction_management_system.repository.AccountRepository;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.repository.BankTransactionRepository;

@Service
public class TransactionHistoryService {

	private static final int MAX_PAGE_SIZE = 100;
	private static final int STATEMENT_BATCH_SIZE = 500;
	private static final String CSV_HEADER =
			"Transaction ID,Date and time,Transaction type,Description,Debit,Credit,Currency,Transaction status\r\n";

	private final AccountRepository accountRepository;
	private final AppUserRepository appUserRepository;
	private final BankTransactionRepository transactionRepository;

	public TransactionHistoryService(
			AccountRepository accountRepository,
			AppUserRepository appUserRepository,
			BankTransactionRepository transactionRepository) {
		this.accountRepository = accountRepository;
		this.appUserRepository = appUserRepository;
		this.transactionRepository = transactionRepository;
	}

	@Transactional(readOnly = true)
	public Page<TransactionHistoryItem> getAccountHistory(
			UUID requestingUserId,
			UUID accountId,
			LocalDate fromDate,
			LocalDate toDate,
			TransactionType type,
			TransactionStatus status,
			int page,
			int size) {
		AppUser user = requireActiveUser(requestingUserId);
		Account account = requireAccessibleAccount(user, accountId);
		validateHistoryFilters(fromDate, toDate, type, page, size);
		DateRange dateRange = dateRange(fromDate, toDate);

		return transactionRepository.findAccountHistory(
				account.getId(),
				dateRange.fromInclusive() != null,
				dateRange.fromInclusive(),
				dateRange.toExclusive() != null,
				dateRange.toExclusive(),
				type != null,
				type,
				status != null,
				status,
				PageRequest.of(page, size));
	}

	@Transactional(readOnly = true)
	public TransactionDetailsResponse getTransactionDetails(
			UUID requestingUserId,
			UUID transactionId) {
		AppUser user = requireActiveUser(requestingUserId);
		boolean administrator = isAdministrator(user);
		UUID customerId = user.getCustomer() == null
				? null
				: user.getCustomer().getId();
		return transactionRepository.findDetailsVisibleToUser(
						transactionId, customerId, administrator, AccountType.SYSTEM)
				.orElseThrow(TransactionNotFoundException::new);
	}

	@Transactional(
			readOnly = true,
			isolation = Isolation.REPEATABLE_READ)
	public byte[] getAccountStatement(
			UUID requestingUserId,
			UUID accountId,
			LocalDate fromDate,
			LocalDate toDate) {
		AppUser user = requireActiveUser(requestingUserId);
		Account account = requireAccessibleAccount(user, accountId);
		DateRange dateRange = dateRange(fromDate, toDate);
		StringBuilder csv = new StringBuilder(CSV_HEADER);
		int page = 0;
		Slice<TransactionHistoryItem> rows;
		do {
			rows = transactionRepository.findAccountStatementRows(
					account.getId(),
					dateRange.fromInclusive() != null,
					dateRange.fromInclusive(),
					dateRange.toExclusive() != null,
					dateRange.toExclusive(),
					PageRequest.of(page, STATEMENT_BATCH_SIZE));
			for (TransactionHistoryItem item : rows.getContent()) {
				appendCsvRow(csv, item);
			}
			page++;
		} while (rows.hasNext());

		return csv.toString().getBytes(StandardCharsets.UTF_8);
	}

	private AppUser requireActiveUser(UUID userId) {
		AppUser user = appUserRepository.findWithRolesAndCustomerById(userId)
				.filter(AppUser::isActiveCustomer)
				.filter(currentUser -> !currentUser.isLockedAt(
						OffsetDateTime.now(ZoneOffset.UTC)))
				.orElseThrow(() ->
						new AccessDeniedException("An active authenticated user is required."));
		if (!isAdministrator(user) && !isCustomer(user)) {
			throw new AccessDeniedException(
					"Only ADMIN and CUSTOMER users can view transaction data.");
		}
		return user;
	}

	private Account requireAccessibleAccount(AppUser user, UUID accountId) {
		if (isAdministrator(user)) {
			return accountRepository.findCustomerAccountById(accountId, AccountType.SYSTEM)
					.orElseThrow(() -> new AccountNotFoundException(accountId));
		}
		if (isCustomer(user)) {
			return accountRepository.findCustomerAccountByIdAndCustomerId(
							accountId, user.getCustomer().getId(), AccountType.SYSTEM)
					.orElseThrow(() -> new AccountNotFoundException(accountId));
		}
		throw new AccessDeniedException("You do not have permission to view this account.");
	}

	private void validateHistoryFilters(
			LocalDate fromDate,
			LocalDate toDate,
			TransactionType type,
			int page,
			int size) {
		if (page < 0) {
			throw new InvalidTransactionRequestException("Page must be zero or greater.");
		}
		if (size < 1 || size > MAX_PAGE_SIZE) {
			throw new InvalidTransactionRequestException(
					"Page size must be between 1 and " + MAX_PAGE_SIZE + ".");
		}
		validateDateOrder(fromDate, toDate);
	}

	private DateRange dateRange(LocalDate fromDate, LocalDate toDate) {
		validateDateOrder(fromDate, toDate);
		try {
			OffsetDateTime fromInclusive = fromDate == null
					? null
					: fromDate.atStartOfDay().atOffset(ZoneOffset.UTC);
			OffsetDateTime toExclusive = toDate == null
					? null
					: toDate.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);
			return new DateRange(fromInclusive, toExclusive);
		} catch (DateTimeException exception) {
			throw new InvalidTransactionRequestException(
					"Date filters are outside the supported range.");
		}
	}

	private void validateDateOrder(LocalDate fromDate, LocalDate toDate) {
		if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
			throw new InvalidTransactionRequestException(
					"fromDate must be on or before toDate.");
		}
	}

	private boolean isAdministrator(AppUser user) {
		return user.getRoles().stream()
				.anyMatch(role -> role.getCode().equals("ADMIN"));
	}

	private boolean isCustomer(AppUser user) {
		return user.getCustomer() != null
				&& user.getRoles().stream()
						.anyMatch(role -> role.getCode().equals("CUSTOMER"));
	}

	private void appendCsvRow(StringBuilder csv, TransactionHistoryItem item) {
		csv.append(csvField(item.transactionId().toString())).append(',')
				.append(csvField(item.createdAt()
						.withOffsetSameInstant(ZoneOffset.UTC)
						.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))).append(',')
				.append(csvField(item.type().name())).append(',')
				.append(csvField(safeDescription(item.description()))).append(',')
				.append(csvField(amountOrEmpty(item.debit()))).append(',')
				.append(csvField(amountOrEmpty(item.credit()))).append(',')
				.append(csvField(item.currency())).append(',')
				.append(csvField(item.status().name())).append("\r\n");
	}

	private String safeDescription(String description) {
		if (description == null || description.isEmpty()) {
			return "";
		}
		if (description.charAt(0) == '\t'
				|| description.charAt(0) == '\r'
				|| description.charAt(0) == '\n') {
			return "'" + description;
		}
		int firstNonWhitespace = 0;
		while (firstNonWhitespace < description.length()) {
			char character = description.charAt(firstNonWhitespace);
			if (!Character.isWhitespace(character)
					&& !Character.isSpaceChar(character)
					&& character != '\uFEFF') {
				break;
			}
			firstNonWhitespace++;
		}
		if (firstNonWhitespace < description.length()
				&& "=+-@".indexOf(description.charAt(firstNonWhitespace)) >= 0) {
			return "'" + description;
		}
		return description;
	}

	private String csvField(String value) {
		return "\"" + value.replace("\"", "\"\"") + "\"";
	}

	private String amountOrEmpty(BigDecimal amount) {
		return amount == null ? "" : amount.toPlainString();
	}

	private record DateRange(
			OffsetDateTime fromInclusive,
			OffsetDateTime toExclusive) {
	}
}
