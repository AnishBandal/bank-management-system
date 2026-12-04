package banking_transaction_management_system.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.TestPropertySource;

import banking_transaction_management_system.dto.AccountResponse;
import banking_transaction_management_system.dto.CreateAccountRequest;
import banking_transaction_management_system.dto.CreateCustomerRequest;
import banking_transaction_management_system.dto.CustomerResponse;
import banking_transaction_management_system.dto.ReverseTransactionRequest;
import banking_transaction_management_system.dto.TransactionRequest;
import banking_transaction_management_system.dto.TransactionResponse;
import banking_transaction_management_system.dto.TransferRequest;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.entity.AuditEventType;
import banking_transaction_management_system.entity.AuditOutcome;
import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.entity.Customer;
import banking_transaction_management_system.entity.LedgerEntry;
import banking_transaction_management_system.entity.LedgerEntrySide;
import banking_transaction_management_system.entity.Role;
import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.entity.TransactionType;
import banking_transaction_management_system.exception.AccountNotFoundException;
import banking_transaction_management_system.exception.IdempotencyKeyReuseException;
import banking_transaction_management_system.exception.InvalidTransactionRequestException;
import banking_transaction_management_system.exception.InvalidTransactionStateException;
import banking_transaction_management_system.exception.SystemAccountUnavailableException;
import banking_transaction_management_system.repository.AccountRepository;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.repository.BankTransactionRepository;
import banking_transaction_management_system.repository.CustomerRepository;
import banking_transaction_management_system.repository.LedgerEntryRepository;
import banking_transaction_management_system.repository.RoleRepository;

@SpringBootTest
@TestPropertySource(properties = {
		"spring.datasource.url=${BTMS_TRANSACTION_TEST_DB_URL}",
		"security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@EnabledIfEnvironmentVariable(
		named = "BTMS_TRANSACTION_TEST_DB_URL",
		matches = "jdbc:postgresql:.+")
class TransactionServiceIntegrationTest {

	private static final String PASSWORD = "transaction-test-password";

	@Autowired
	private TransactionService transactionService;

	@Autowired
	private AccountService accountService;

	@Autowired
	private CustomerService customerService;

	@Autowired
	private AccountRepository accountRepository;

	@Autowired
	private AppUserRepository appUserRepository;

	@Autowired
	private BankTransactionRepository transactionRepository;

	@MockitoSpyBean
	private LedgerEntryRepository ledgerEntryRepository;

	@MockitoSpyBean
	private AuditService auditService;

	@Autowired
	private CustomerRepository customerRepository;

	@Autowired
	private RoleRepository roleRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void depositUpdatesBalancesAndPostsDebitAndCredit() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID systemAccountId = systemAccountId("INR");
		BigDecimal systemBalanceBefore = balance(systemAccountId);
		TransactionRequest request = request(
				accounts.customerAccountId(), "5000.00", "deposit-success");

		TransactionResponse transaction = transactionService.deposit(
				accounts.customerUserId(), request);

		assertEquals(TransactionStatus.SUCCESS, transaction.status());
		assertEquals("DEPOSIT", transaction.type().name());
		assertNotNull(transaction.referenceNumber());
		assertEquals(accounts.customerAccountId(), transaction.destinationAccountId());
		assertEquals(systemAccountId, transaction.sourceAccountId());
		assertMoney("5000.00", transaction.amount());
		assertMoney("5000.00", balance(accounts.customerAccountId()));
		assertMoney(systemBalanceBefore.subtract(new BigDecimal("5000.00")),
				balance(systemAccountId));
		assertEquals(1, jdbcTemplate.queryForObject(
				"""
				SELECT COUNT(*) FROM audit_logs
				WHERE event_type = 'DEPOSIT_SUCCESS' AND entity_id = ?
				  AND actor_user_id = ?
				""",
				Integer.class,
				transaction.id(),
				accounts.customerUserId()));

		List<LedgerEntry> entries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(transaction.id());
		assertEquals(2, entries.size());
		assertLedgerEntry(entries.get(0), systemAccountId, LedgerEntrySide.DEBIT, "5000.00",
				systemBalanceBefore.subtract(new BigDecimal("5000.00")));
		assertLedgerEntry(entries.get(1), accounts.customerAccountId(),
				LedgerEntrySide.CREDIT, "5000.00", new BigDecimal("5000.00"));
	}

	@Test
	void auditFailureRollsBackTheFinancialOperation() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID systemAccountId = systemAccountId("INR");
		BigDecimal customerBalanceBefore = balance(accounts.customerAccountId());
		BigDecimal systemBalanceBefore = balance(systemAccountId);
		String idempotencyKey = "audit-failure-" + UUID.randomUUID();
		doThrow(new IllegalStateException("Audit persistence failed."))
				.when(auditService)
				.record(
						eq(accounts.customerUserId()),
						eq(AuditEventType.DEPOSIT_SUCCESS),
						eq(AuditEntityType.TRANSACTION),
						any(UUID.class),
						eq(AuditOutcome.SUCCESS),
						isNull(),
						anyMap());

		assertThrows(
				IllegalStateException.class,
				() -> transactionService.deposit(
						accounts.customerUserId(),
						new TransactionRequest(
								accounts.customerAccountId(),
								new BigDecimal("100.00"),
								"Rollback on audit failure",
								idempotencyKey)));

		assertMoney(customerBalanceBefore, balance(accounts.customerAccountId()));
		assertMoney(systemBalanceBefore, balance(systemAccountId));
		assertTrue(transactionRepository
				.findByInitiatedByUser_IdAndIdempotencyKey(
						accounts.customerUserId(), idempotencyKey)
				.isEmpty());
	}

	@Test
	void auditRowsCannotBeUpdated() {
		auditService.record(
				null,
				AuditEventType.UNAUTHENTICATED_ACCESS,
				AuditEntityType.SYSTEM,
				null,
				AuditOutcome.FAILURE,
				"APPEND_ONLY_TEST",
				java.util.Map.of());
		Long auditLogId = jdbcTemplate.queryForObject(
				"SELECT id FROM audit_logs WHERE reason = 'APPEND_ONLY_TEST' ORDER BY id DESC LIMIT 1",
				Long.class);

		assertThrows(
				DataIntegrityViolationException.class,
				() -> jdbcTemplate.update(
						"UPDATE audit_logs SET reason = 'changed' WHERE id = ?", auditLogId));
	}

	@Test
	void withdrawalUpdatesBalancesAndPostsDebitAndCredit() {
		TestAccounts accounts = createTestAccounts("INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "1000.00", "withdraw-fund"));
		UUID systemAccountId = systemAccountId("INR");
		BigDecimal systemBalanceBefore = balance(systemAccountId);

		TransactionResponse transaction = transactionService.withdraw(
				accounts.customerUserId(),
				request(accounts.customerAccountId(), "400.00", "withdraw-success"));

		assertEquals(TransactionStatus.SUCCESS, transaction.status());
		assertEquals(accounts.customerAccountId(), transaction.sourceAccountId());
		assertEquals(systemAccountId, transaction.destinationAccountId());
		assertMoney("600.00", balance(accounts.customerAccountId()));
		assertMoney(systemBalanceBefore.add(new BigDecimal("400.00")),
				balance(systemAccountId));

		List<LedgerEntry> entries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(transaction.id());
		assertEquals(2, entries.size());
		assertLedgerEntry(entries.get(0), accounts.customerAccountId(),
				LedgerEntrySide.DEBIT, "400.00", new BigDecimal("600.00"));
		assertLedgerEntry(entries.get(1), systemAccountId,
				LedgerEntrySide.CREDIT, "400.00", systemBalanceBefore.add(new BigDecimal("400.00")));
	}

	@Test
	void transferMovesFundsBetweenOwnedAccountsAndPostsTwoLedgerEntries() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "1000.00", "transfer-funding"));
		UUID systemId = systemAccountId("INR");
		BigDecimal systemBalanceAfterDeposit = balance(systemId);

		TransactionResponse transaction = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.customerAccountId(), destinationAccountId,
						"325.50", "transfer-success"));

		assertEquals(TransactionType.TRANSFER, transaction.type());
		assertEquals(TransactionStatus.SUCCESS, transaction.status());
		assertEquals(accounts.customerAccountId(), transaction.sourceAccountId());
		assertEquals(destinationAccountId, transaction.destinationAccountId());
		assertEquals("INR", transaction.currency());
		assertMoney("325.50", transaction.amount());
		assertMoney("674.50", balance(accounts.customerAccountId()));
		assertMoney("325.50", balance(destinationAccountId));
		assertMoney(systemBalanceAfterDeposit, balance(systemId));

		List<LedgerEntry> entries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(transaction.id());
		assertEquals(2, entries.size());
		assertLedgerEntry(entries.get(0), accounts.customerAccountId(),
				LedgerEntrySide.DEBIT, "325.50", new BigDecimal("674.50"));
		assertLedgerEntry(entries.get(1), destinationAccountId,
				LedgerEntrySide.CREDIT, "325.50", new BigDecimal("325.50"));
	}

	@Test
	void transferRejectsInsufficientBalanceWithoutChangingEitherAccount() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");

		TransactionResponse transaction = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.customerAccountId(), destinationAccountId,
						"1.00", "transfer-no-funds"));

		assertEquals(TransactionStatus.REJECTED, transaction.status());
		assertEquals("INSUFFICIENT_FUNDS", transaction.failureCode());
		assertMoney("0.00", balance(accounts.customerAccountId()));
		assertMoney("0.00", balance(destinationAccountId));
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(transaction.id()).isEmpty());
	}

	@Test
	void transferRejectsSameAccountDifferentCurrencyAndInactiveAccounts() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");
		UUID differentCurrencyAccountId = createAdditionalAccount(accounts, "USD");

		assertThrows(InvalidTransactionRequestException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.customerAccountId(),
								accounts.customerAccountId(), "1.00", "transfer-self")));
		assertThrows(InvalidTransactionRequestException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.customerAccountId(),
								differentCurrencyAccountId, "1.00", "transfer-currency")));

		accountService.freezeAccount(accounts.adminUserId(), accounts.customerAccountId());
		TransactionResponse frozen = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.customerAccountId(), destinationAccountId,
						"1.00", "transfer-frozen"));
		assertEquals(TransactionStatus.REJECTED, frozen.status());
		assertEquals("ACCOUNT_NOT_ACTIVE", frozen.failureCode());
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(frozen.id()).isEmpty());

		accountService.activateAccount(accounts.adminUserId(),
				accounts.customerAccountId());
		jdbcTemplate.update(
				"UPDATE accounts SET status = 'INACTIVE' WHERE id = ?",
				destinationAccountId);
		TransactionResponse inactive = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.customerAccountId(), destinationAccountId,
						"1.00", "transfer-inactive"));
		assertEquals(TransactionStatus.REJECTED, inactive.status());
		assertEquals("ACCOUNT_NOT_ACTIVE", inactive.failureCode());

		UUID closedAccountId = createAdditionalAccount(accounts, "INR");
		accountService.closeAccount(accounts.adminUserId(), closedAccountId);
		TransactionResponse closed = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(closedAccountId, accounts.customerAccountId(),
						"1.00", "transfer-closed"));
		assertEquals(TransactionStatus.REJECTED, closed.status());
		assertEquals("ACCOUNT_NOT_ACTIVE", closed.failureCode());
	}

	@Test
	void customerCannotTransferFromOrToAnotherCustomersAccount() {
		TestAccounts customer = createTestAccounts("INR");
		TestAccounts anotherCustomer = createTestAccounts("INR");

		assertThrows(AccountNotFoundException.class,
				() -> transactionService.transfer(
						customer.customerUserId(),
						transferRequest(customer.customerAccountId(),
								anotherCustomer.customerAccountId(), "1.00",
								"transfer-foreign-destination")));
		assertThrows(AccountNotFoundException.class,
				() -> transactionService.transfer(
						customer.customerUserId(),
						transferRequest(anotherCustomer.customerAccountId(),
								customer.customerAccountId(), "1.00",
								"transfer-foreign-source")));
	}

	@Test
	void administratorCannotInitiateTransfer() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");

		assertThrows(AccessDeniedException.class,
				() -> transactionService.transfer(
						accounts.adminUserId(),
						transferRequest(accounts.customerAccountId(), destinationAccountId,
								"1.00", "transfer-admin")));
		assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.adminUserId(), "transfer-admin"));
	}

	@Test
	void sameTransferIdempotencyKeyReturnsExistingTransactionAndRejectsChangedRequest() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "200.00", "transfer-idempotency-funding"));
		TransferRequest request = transferRequest(
				accounts.customerAccountId(), destinationAccountId,
				"75.00", "transfer-idempotency");

		TransactionResponse first = transactionService.transfer(
				accounts.customerUserId(), request);
		TransactionResponse replay = transactionService.transfer(
				accounts.customerUserId(), request);

		assertEquals(first.id(), replay.id());
		assertMoney("125.00", balance(accounts.customerAccountId()));
		assertMoney("75.00", balance(destinationAccountId));
		assertEquals(1, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.customerUserId(), "transfer-idempotency"));
		assertEquals(2, ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(first.id()).size());
		assertThrows(IdempotencyKeyReuseException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.customerAccountId(), destinationAccountId,
								"76.00", "transfer-idempotency")));
		assertMoney("125.00", balance(accounts.customerAccountId()));
	}

	@Test
	void insufficientFundsAreRecordedAsRejectedWithoutBalanceOrLedgerChanges() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID systemAccountId = systemAccountId("INR");
		BigDecimal systemBalanceBefore = balance(systemAccountId);

		TransactionResponse transaction = transactionService.withdraw(
				accounts.customerUserId(),
				request(accounts.customerAccountId(), "1.00", "insufficient-funds"));

		assertEquals(TransactionStatus.REJECTED, transaction.status());
		assertEquals("INSUFFICIENT_FUNDS", transaction.failureCode());
		assertMoney("0.00", balance(accounts.customerAccountId()));
		assertMoney(systemBalanceBefore, balance(systemAccountId));
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(transaction.id()).isEmpty());
	}

	@Test
	void rejectsZeroNegativeAndOverPrecisionAmountsBeforeCreatingTransactions() {
		TestAccounts accounts = createTestAccounts("INR");

		for (String amount : List.of("0.00", "-1.00", "1.001")) {
			String key = "invalid-" + amount;
			assertThrows(InvalidTransactionRequestException.class,
					() -> transactionService.deposit(
							accounts.customerUserId(),
							request(accounts.customerAccountId(), amount, key)));
			assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
					accounts.customerUserId(), key));
		}
	}

	@Test
	void frozenAccountIsRejectedWithoutLedgerEntries() {
		TestAccounts accounts = createTestAccounts("INR");
		accountService.freezeAccount(
				accounts.adminUserId(), accounts.customerAccountId());

		TransactionResponse transaction = transactionService.deposit(
				accounts.customerUserId(),
				request(accounts.customerAccountId(), "10.00", "frozen-account"));

		assertEquals(TransactionStatus.REJECTED, transaction.status());
		assertEquals("ACCOUNT_NOT_ACTIVE", transaction.failureCode());
		assertMoney("0.00", balance(accounts.customerAccountId()));
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(transaction.id()).isEmpty());
	}

	@Test
	void inactiveAccountIsRejectedWithoutLedgerEntries() {
		TestAccounts accounts = createTestAccounts("INR");
		jdbcTemplate.update(
				"UPDATE accounts SET status = 'INACTIVE' WHERE id = ?",
				accounts.customerAccountId());

		TransactionResponse transaction = transactionService.withdraw(
				accounts.customerUserId(),
				request(accounts.customerAccountId(), "10.00", "inactive-account"));

		assertEquals(TransactionStatus.REJECTED, transaction.status());
		assertEquals("ACCOUNT_NOT_ACTIVE", transaction.failureCode());
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(transaction.id()).isEmpty());
	}

	@Test
	void closedAccountIsRejectedWithoutLedgerEntries() {
		TestAccounts accounts = createTestAccounts("INR");
		accountService.closeAccount(
				accounts.adminUserId(), accounts.customerAccountId());

		TransactionResponse transaction = transactionService.deposit(
				accounts.customerUserId(),
				request(accounts.customerAccountId(), "10.00", "closed-account"));

		assertEquals(TransactionStatus.REJECTED, transaction.status());
		assertEquals("ACCOUNT_NOT_ACTIVE", transaction.failureCode());
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(transaction.id()).isEmpty());
	}

	@Test
	void customerCannotTransactOnAnotherCustomersAccount() {
		TestAccounts firstCustomer = createTestAccounts("INR");
		TestAccounts secondCustomer = createTestAccounts("INR");

		assertThrows(AccountNotFoundException.class,
				() -> transactionService.deposit(
						firstCustomer.customerUserId(),
						request(secondCustomer.customerAccountId(), "1.00", "foreign-account")));
		assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				firstCustomer.customerUserId(), "foreign-account"));
	}

	@Test
	void administratorCannotInitiateCustomerTransactions() {
		TestAccounts accounts = createTestAccounts("INR");

		assertThrows(AccessDeniedException.class,
				() -> transactionService.deposit(
						accounts.adminUserId(),
						request(accounts.customerAccountId(), "1.00", "admin-transaction")));
		assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.adminUserId(), "admin-transaction"));
	}

	@Test
	void sameIdempotencyKeyAndRequestReturnsExistingTransaction() {
		TestAccounts accounts = createTestAccounts("INR");
		TransactionRequest request = request(
				accounts.customerAccountId(), "100.00", "same-request");

		TransactionResponse first = transactionService.deposit(
				accounts.customerUserId(), request);
		TransactionResponse replay = transactionService.deposit(
				accounts.customerUserId(), request);

		assertEquals(first.id(), replay.id());
		assertEquals(first.referenceNumber(), replay.referenceNumber());
		assertMoney("100.00", balance(accounts.customerAccountId()));
		assertEquals(1, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.customerUserId(), "same-request"));
		assertEquals(2, ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(first.id()).size());
	}

	@Test
	void sameIdempotencyKeyWithDifferentRequestIsRejected() {
		TestAccounts accounts = createTestAccounts("INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "100.00", "different-request"));

		assertThrows(IdempotencyKeyReuseException.class,
				() -> transactionService.deposit(
						accounts.customerUserId(),
						request(accounts.customerAccountId(), "200.00", "different-request")));
		assertMoney("100.00", balance(accounts.customerAccountId()));
		assertEquals(1, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.customerUserId(), "different-request"));
	}

	@Test
	void missingSystemAccountRollsBackWithoutCreatingTransaction() {
		TestAccounts accounts = createTestAccounts("QZX");

		assertThrows(SystemAccountUnavailableException.class,
				() -> transactionService.deposit(
						accounts.customerUserId(),
						request(accounts.customerAccountId(), "10.00", "missing-system")));
		assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.customerUserId(), "missing-system"));
		assertMoney("0.00", balance(accounts.customerAccountId()));
	}

	@Test
	void technicalFailureRollsBackTransactionAndBothBalances() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID systemAccountId = systemAccountId("INR");
		BigDecimal systemBalanceBefore = balance(systemAccountId);
		long ledgerCountBefore = ledgerEntryRepository.count();
		doThrow(new DataIntegrityViolationException("simulated ledger failure"))
				.when(ledgerEntryRepository).saveAllAndFlush(anyIterable());

		assertThrows(DataIntegrityViolationException.class,
				() -> transactionService.deposit(
						accounts.customerUserId(),
						request(accounts.customerAccountId(), "25.00", "rollback-test")));

		assertMoney("0.00", balance(accounts.customerAccountId()));
		assertMoney(systemBalanceBefore, balance(systemAccountId));
		assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.customerUserId(), "rollback-test"));
		assertEquals(ledgerCountBefore, ledgerEntryRepository.count());
	}

	@Test
	void concurrentWithdrawalsCannotOverdrawCustomerAccount() throws Exception {
		TestAccounts accounts = createTestAccounts("INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "1000.00", "concurrent-funding"));
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<TransactionResponse> first = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.withdraw(accounts.customerUserId(),
						request(accounts.customerAccountId(), "700.00", "concurrent-one"));
			});
			Future<TransactionResponse> second = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.withdraw(accounts.customerUserId(),
						request(accounts.customerAccountId(), "700.00", "concurrent-two"));
			});
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();

			TransactionResponse firstResult = first.get(30, TimeUnit.SECONDS);
			TransactionResponse secondResult = second.get(30, TimeUnit.SECONDS);

			assertNotEquals(firstResult.status(), secondResult.status());
			assertEquals(1, List.of(firstResult, secondResult).stream()
					.filter(result -> result.status() == TransactionStatus.SUCCESS).count());
			assertEquals(1, List.of(firstResult, secondResult).stream()
					.filter(result -> result.status() == TransactionStatus.REJECTED).count());
			assertMoney("300.00", balance(accounts.customerAccountId()));
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void concurrentDuplicateRequestsPostOnlyOnce() throws Exception {
		TestAccounts accounts = createTestAccounts("INR");
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		TransactionRequest request = request(
				accounts.customerAccountId(), "100.00", "concurrent-idempotency");

		try {
			Future<TransactionResponse> first = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.deposit(accounts.customerUserId(), request);
			});
			Future<TransactionResponse> second = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.deposit(accounts.customerUserId(), request);
			});
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();

			TransactionResponse firstResult = first.get(30, TimeUnit.SECONDS);
			TransactionResponse secondResult = second.get(30, TimeUnit.SECONDS);

			assertEquals(firstResult.id(), secondResult.id());
			assertMoney("100.00", balance(accounts.customerAccountId()));
			assertEquals(1, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
					accounts.customerUserId(), "concurrent-idempotency"));
			assertEquals(2, ledgerEntryRepository
					.findByTransaction_IdOrderByIdAsc(firstResult.id()).size());
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void concurrentDuplicateTransfersPostOnlyOnce() throws Exception {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "100.00", "duplicate-transfer-funding"));
		TransferRequest request = transferRequest(
				accounts.customerAccountId(), destinationAccountId,
				"40.00", "concurrent-transfer-idempotency");
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<TransactionResponse> first = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.transfer(accounts.customerUserId(), request);
			});
			Future<TransactionResponse> second = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.transfer(accounts.customerUserId(), request);
			});
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();

			TransactionResponse firstResult = first.get(30, TimeUnit.SECONDS);
			TransactionResponse secondResult = second.get(30, TimeUnit.SECONDS);

			assertEquals(firstResult.id(), secondResult.id());
			assertMoney("60.00", balance(accounts.customerAccountId()));
			assertMoney("40.00", balance(destinationAccountId));
			assertEquals(1, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
					accounts.customerUserId(), "concurrent-transfer-idempotency"));
			assertEquals(2, ledgerEntryRepository
					.findByTransaction_IdOrderByIdAsc(firstResult.id()).size());
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void concurrentDuplicateReversalsPostOnlyOnce() throws Exception {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "100.00", "reversal-duplicate-funding"));
		TransactionResponse original = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.customerAccountId(), destinationAccountId,
						"40.00", "reversal-duplicate-original"));
		ReverseTransactionRequest request =
				reversalRequest("Duplicate request", "reversal-duplicate-key");
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<TransactionResponse> first = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.reverse(
						accounts.customerUserId(), original.id(), request);
			});
			Future<TransactionResponse> second = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.reverse(
						accounts.customerUserId(), original.id(), request);
			});
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();

			TransactionResponse firstResult = first.get(30, TimeUnit.SECONDS);
			TransactionResponse secondResult = second.get(30, TimeUnit.SECONDS);

			assertEquals(firstResult.id(), secondResult.id());
			assertEquals(TransactionType.REVERSAL, firstResult.type());
			assertEquals(TransactionStatus.SUCCESS, firstResult.status());
			assertMoney("100.00", balance(accounts.customerAccountId()));
			assertMoney("0.00", balance(destinationAccountId));
			assertEquals(1, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
					accounts.customerUserId(), "reversal-duplicate-key"));
			assertEquals(2, ledgerEntryRepository
					.findByTransaction_IdOrderByIdAsc(firstResult.id()).size());
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void concurrentReversalsOfOneTransactionAllowOnlyOneSuccess() throws Exception {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "100.00", "reversal-race-funding"));
		TransactionResponse original = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.customerAccountId(), destinationAccountId,
						"40.00", "reversal-race-original"));
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<Object> first = executor.submit(() -> attemptReversal(
					accounts.customerUserId(), original.id(), "reversal-race-one",
					ready, start));
			Future<Object> second = executor.submit(() -> attemptReversal(
					accounts.customerUserId(), original.id(), "reversal-race-two",
					ready, start));
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();

			List<Object> results = List.of(
					first.get(30, TimeUnit.SECONDS),
					second.get(30, TimeUnit.SECONDS));
			assertEquals(1, results.stream()
					.filter(TransactionResponse.class::isInstance).count());
			assertEquals(1, results.stream()
					.filter(InvalidTransactionStateException.class::isInstance).count());
			TransactionResponse successful = results.stream()
					.filter(TransactionResponse.class::isInstance)
					.map(TransactionResponse.class::cast)
					.findFirst()
					.orElseThrow();
			assertEquals(TransactionStatus.SUCCESS, successful.status());
			assertMoney("100.00", balance(accounts.customerAccountId()));
			assertMoney("0.00", balance(destinationAccountId));
			assertEquals(1, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
					accounts.customerUserId(), successful.idempotencyKey()));
			assertEquals(2, ledgerEntryRepository
					.findByTransaction_IdOrderByIdAsc(successful.id()).size());
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void concurrentReversalsWithOverlappingAccountsDoNotDeadlock() throws Exception {
		TestAccounts accounts = createTestAccounts("INR");
		UUID otherAccountId = createAdditionalAccount(accounts, "INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "100.00", "reversal-overlap-fund-one"));
		transactionService.deposit(accounts.customerUserId(),
				request(otherAccountId, "100.00", "reversal-overlap-fund-two"));
		TransactionResponse forward = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.customerAccountId(), otherAccountId,
						"50.00", "reversal-overlap-forward"));
		TransactionResponse backward = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(otherAccountId, accounts.customerAccountId(),
						"25.00", "reversal-overlap-backward"));
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<TransactionResponse> reverseForward = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.reverse(
						accounts.customerUserId(), forward.id(),
						reversalRequest("Reverse forward transfer", "reversal-overlap-one"));
			});
			Future<TransactionResponse> reverseBackward = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.reverse(
						accounts.customerUserId(), backward.id(),
						reversalRequest("Reverse backward transfer", "reversal-overlap-two"));
			});
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();

			assertEquals(TransactionStatus.SUCCESS,
					reverseForward.get(30, TimeUnit.SECONDS).status());
			assertEquals(TransactionStatus.SUCCESS,
					reverseBackward.get(30, TimeUnit.SECONDS).status());
			assertMoney("100.00", balance(accounts.customerAccountId()));
			assertMoney("100.00", balance(otherAccountId));
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void concurrentTransfersWithOverlappingAccountsDoNotDeadlock() throws Exception {
		TestAccounts accounts = createTestAccounts("INR");
		UUID otherAccountId = createAdditionalAccount(accounts, "INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "1000.00", "overlap-fund-source"));
		transactionService.deposit(accounts.customerUserId(),
				request(otherAccountId, "1000.00", "overlap-fund-destination"));
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<TransactionResponse> forward = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.customerAccountId(), otherAccountId,
								"100.00", "overlap-forward"));
			});
			Future<TransactionResponse> reverse = executor.submit(() -> {
				ready.countDown();
				start.await();
				return transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(otherAccountId, accounts.customerAccountId(),
								"100.00", "overlap-reverse"));
			});
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();

			assertEquals(TransactionStatus.SUCCESS,
					forward.get(30, TimeUnit.SECONDS).status());
			assertEquals(TransactionStatus.SUCCESS,
					reverse.get(30, TimeUnit.SECONDS).status());
			assertMoney("1000.00", balance(accounts.customerAccountId()));
			assertMoney("1000.00", balance(otherAccountId));
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void transferFailureDuringLedgerWriteRollsBackBothBalancesAndTransaction() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "100.00", "transfer-rollback-funding"));
		BigDecimal sourceBalanceBefore = balance(accounts.customerAccountId());
		BigDecimal destinationBalanceBefore = balance(destinationAccountId);
		long ledgerCountBefore = ledgerEntryRepository.count();
		doThrow(new DataIntegrityViolationException("simulated ledger failure"))
				.when(ledgerEntryRepository).saveAllAndFlush(anyIterable());

		assertThrows(DataIntegrityViolationException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.customerAccountId(), destinationAccountId,
								"25.00", "transfer-rollback")));

		assertMoney(sourceBalanceBefore, balance(accounts.customerAccountId()));
		assertMoney(destinationBalanceBefore, balance(destinationAccountId));
		assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.customerUserId(), "transfer-rollback"));
		assertEquals(ledgerCountBefore, ledgerEntryRepository.count());
	}

	@Test
	void reversalFailureDuringLedgerWriteRollsBackBalancesAndTransaction() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID destinationAccountId = createAdditionalAccount(accounts, "INR");
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.customerAccountId(), "100.00", "reversal-rollback-funding"));
		TransactionResponse original = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.customerAccountId(), destinationAccountId,
						"40.00", "reversal-rollback-original"));
		BigDecimal sourceBefore = balance(accounts.customerAccountId());
		BigDecimal destinationBefore = balance(destinationAccountId);
		long ledgerCountBefore = ledgerEntryRepository.count();
		doThrow(new DataIntegrityViolationException("simulated ledger failure"))
				.when(ledgerEntryRepository).saveAllAndFlush(anyIterable());

		assertThrows(DataIntegrityViolationException.class,
				() -> transactionService.reverse(
						accounts.customerUserId(),
						original.id(),
						reversalRequest("Rollback test", "reversal-rollback")));

		assertMoney(sourceBefore, balance(accounts.customerAccountId()));
		assertMoney(destinationBefore, balance(destinationAccountId));
		assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.customerUserId(), "reversal-rollback"));
		assertEquals(ledgerCountBefore, ledgerEntryRepository.count());
		assertEquals(2, ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(original.id()).size());
	}

	private Object attemptReversal(
			UUID userId,
			UUID transactionId,
			String key,
			CountDownLatch ready,
			CountDownLatch start) throws InterruptedException {
		ready.countDown();
		start.await();
		try {
			return transactionService.reverse(
					userId, transactionId, reversalRequest("Concurrent reversal", key));
		} catch (InvalidTransactionStateException exception) {
			return exception;
		}
	}

	private TestAccounts createTestAccounts(String currency) {
		CustomerResponse customer = customerService.createCustomer(new CreateCustomerRequest(
				"Test", "Customer", "transaction-" + UUID.randomUUID() + "@example.test",
				"+14155552671", LocalDate.of(1990, 12, 10), null, null,
				"Test City", null, "10000", "US"));
		String passwordHash = passwordEncoder.encode(PASSWORD);
		Role adminRole = roleRepository.findById("ADMIN").orElseThrow();
		Role customerRole = roleRepository.findById("CUSTOMER").orElseThrow();
		AppUser admin = appUserRepository.saveAndFlush(new AppUser(
				null, "transaction-admin-" + UUID.randomUUID(), passwordHash, adminRole));
		Customer customerEntity = customerRepository.findById(customer.id()).orElseThrow();
		AppUser user = appUserRepository.saveAndFlush(new AppUser(
				customerEntity,
				"transaction-customer-" + UUID.randomUUID(),
				passwordHash,
				customerRole));
		AccountResponse account = accountService.createAccount(
				admin.getId(),
				new CreateAccountRequest(customer.id(), AccountType.SAVINGS, currency));
		return new TestAccounts(admin.getId(), user.getId(), customer.id(), account.id());
	}

	private UUID systemAccountId(String currency) {
		return jdbcTemplate.queryForObject(
				"""
				SELECT id
				FROM accounts
				WHERE account_type_code = 'SYSTEM' AND currency = ?
				ORDER BY id
				LIMIT 1
				""",
				UUID.class,
				currency);
	}

	private BigDecimal balance(UUID accountId) {
		return jdbcTemplate.queryForObject(
				"SELECT balance FROM accounts WHERE id = ?",
				BigDecimal.class,
				accountId);
	}

	private TransactionRequest request(UUID accountId, String amount, String key) {
		return new TransactionRequest(
				accountId, new BigDecimal(amount), "Integration test", key);
	}

	private UUID createAdditionalAccount(TestAccounts accounts, String currency) {
		AccountResponse account = accountService.createAccount(
				accounts.adminUserId(),
				new CreateAccountRequest(
						accounts.customerId(), AccountType.SAVINGS, currency));
		return account.id();
	}

	private TransferRequest transferRequest(
			UUID sourceAccountId,
			UUID destinationAccountId,
			String amount,
			String key) {
		return new TransferRequest(
				sourceAccountId,
				destinationAccountId,
				new BigDecimal(amount),
				"Integration test transfer",
				key);
	}

	private ReverseTransactionRequest reversalRequest(String description, String key) {
		return new ReverseTransactionRequest(description, key);
	}

	private void assertLedgerEntry(
			LedgerEntry entry,
			UUID accountId,
			LedgerEntrySide side,
			String amount,
			BigDecimal balanceAfter) {
		assertEquals(accountId, entry.getAccount().getId());
		assertEquals(side, entry.getSide());
		assertMoney(amount, entry.getAmount());
		assertMoney(balanceAfter, entry.getBalanceAfter());
	}

	private void assertMoney(String expected, BigDecimal actual) {
		assertMoney(new BigDecimal(expected), actual);
	}

	private void assertMoney(BigDecimal expected, BigDecimal actual) {
		assertEquals(0, expected.compareTo(actual));
	}

	private record TestAccounts(
			UUID adminUserId,
			UUID customerUserId,
			UUID customerId,
			UUID customerAccountId) {
	}
}
