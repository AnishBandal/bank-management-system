package banking_transaction_management_system.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.doThrow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.AccountResponse;
import banking_transaction_management_system.dto.CreateAccountRequest;
import banking_transaction_management_system.dto.CreateCustomerRequest;
import banking_transaction_management_system.dto.CustomerResponse;
import banking_transaction_management_system.dto.ReverseTransactionRequest;
import banking_transaction_management_system.dto.TransactionRequest;
import banking_transaction_management_system.dto.TransactionResponse;
import banking_transaction_management_system.dto.TransferRequest;
import banking_transaction_management_system.entity.Account;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.entity.BankTransaction;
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
import banking_transaction_management_system.exception.TransactionNotFoundException;
import banking_transaction_management_system.repository.AccountRepository;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.repository.BankTransactionRepository;
import banking_transaction_management_system.repository.CustomerRepository;
import banking_transaction_management_system.repository.LedgerEntryRepository;
import banking_transaction_management_system.repository.RoleRepository;

@SpringBootTest
@Transactional
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@EnabledIfEnvironmentVariable(named = "BTMS_DB_URL", matches = "jdbc:postgresql:.+")
class TransactionServicePostgresTest {

	private static final String PASSWORD = "transaction-postgres-test-password";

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

	@Autowired
	private CustomerRepository customerRepository;

	@MockitoSpyBean
	private LedgerEntryRepository ledgerEntryRepository;

	@Autowired
	private RoleRepository roleRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void postsValidDoubleEntryBeforeTestRollback() {
		TestAccounts accounts = createTestAccounts();
		UUID systemId = systemAccountId();
		BigDecimal systemBalanceBefore = balance(systemId);

		TransactionResponse transaction = transactionService.deposit(
				accounts.customerUserId(),
				request(accounts.accountId(), "250.00", "postgres-deposit"));
		checkDeferredConstraints();

		assertEquals(TransactionStatus.SUCCESS, transaction.status());
		assertNotNull(transaction.referenceNumber());
		assertEquals(systemId, transaction.sourceAccountId());
		assertEquals(accounts.accountId(), transaction.destinationAccountId());
		assertMoney("250.00", balance(accounts.accountId()));
		assertMoney(systemBalanceBefore.subtract(new BigDecimal("250.00")), balance(systemId));
		List<LedgerEntry> entries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(transaction.id());
		assertEquals(2, entries.size());
		assertLedgerEntry(entries.get(0), systemId, LedgerEntrySide.DEBIT, "250.00");
		assertLedgerEntry(entries.get(1), accounts.accountId(), LedgerEntrySide.CREDIT, "250.00");
	}

	@Test
	void withdrawalCommitsCorrectSourceAndDestinationEntries() {
		TestAccounts accounts = createTestAccounts();
		TransactionResponse deposit = transactionService.deposit(
				accounts.customerUserId(),
				request(accounts.accountId(), "400.00", "postgres-funding"));
		TransactionResponse withdrawal = transactionService.withdraw(
				accounts.customerUserId(),
				request(accounts.accountId(), "125.00", "postgres-withdrawal"));
		checkDeferredConstraints();

		assertEquals(TransactionStatus.SUCCESS, deposit.status());
		assertEquals(TransactionStatus.SUCCESS, withdrawal.status());
		assertEquals(accounts.accountId(), withdrawal.sourceAccountId());
		assertMoney("275.00", balance(accounts.accountId()));
		List<LedgerEntry> entries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(withdrawal.id());
		assertEquals(2, entries.size());
		assertLedgerEntry(entries.get(0), accounts.accountId(), LedgerEntrySide.DEBIT, "125.00");
		assertLedgerEntry(entries.get(1), systemAccountId(), LedgerEntrySide.CREDIT, "125.00");
	}

	@Test
	void transferUpdatesBothBalancesAndPostsExactlyTwoEntries() {
		TestAccounts accounts = createTestAccounts();
		UUID destinationAccountId = createAdditionalAccount(accounts);
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.accountId(), "500.00", "transfer-funding"));

		TransactionResponse transfer = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.accountId(), destinationAccountId,
						"125.00", "postgres-transfer"));
		checkDeferredConstraints();

		assertEquals(TransactionType.TRANSFER, transfer.type());
		assertEquals(TransactionStatus.SUCCESS, transfer.status());
		assertEquals(accounts.accountId(), transfer.sourceAccountId());
		assertEquals(destinationAccountId, transfer.destinationAccountId());
		assertMoney("375.00", balance(accounts.accountId()));
		assertMoney("125.00", balance(destinationAccountId));
		List<LedgerEntry> entries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(transfer.id());
		assertEquals(2, entries.size());
		assertLedgerEntry(entries.get(0), accounts.accountId(),
				LedgerEntrySide.DEBIT, "125.00", new BigDecimal("375.00"));
		assertLedgerEntry(entries.get(1), destinationAccountId,
				LedgerEntrySide.CREDIT, "125.00", new BigDecimal("125.00"));
	}

	@Test
	void depositReversalRestoresBalancesAndLeavesOriginalLedgerUntouched() {
		TestAccounts accounts = createTestAccounts();
		UUID systemId = systemAccountId();
		BigDecimal systemBalanceBefore = balance(systemId);
		TransactionResponse deposit = transactionService.deposit(
				accounts.customerUserId(),
				request(accounts.accountId(), "250.00", "reversal-deposit"));
		List<LedgerEntry> originalEntries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(deposit.id());

		TransactionResponse reversal = transactionService.reverse(
				accounts.customerUserId(),
				deposit.id(),
				reversalRequest("Deposit correction", "reverse-deposit"));
		checkDeferredConstraints();

		assertEquals(TransactionType.REVERSAL, reversal.type());
		assertEquals(TransactionStatus.SUCCESS, reversal.status());
		assertEquals(accounts.accountId(), reversal.sourceAccountId());
		assertEquals(systemId, reversal.destinationAccountId());
		assertEquals("INR", reversal.currency());
		assertMoney("250.00", reversal.amount());
		assertMoney("0.00", balance(accounts.accountId()));
		assertMoney(systemBalanceBefore, balance(systemId));
		List<LedgerEntry> reversalEntries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(reversal.id());
		assertEquals(2, reversalEntries.size());
		assertLedgerEntry(reversalEntries.get(0), accounts.accountId(),
				LedgerEntrySide.DEBIT, "250.00", new BigDecimal("0.00"));
		assertLedgerEntry(reversalEntries.get(1), systemId,
				LedgerEntrySide.CREDIT, "250.00", systemBalanceBefore);
		assertEquals(2, originalEntries.size());
		assertLedgerEntry(originalEntries.get(0), systemId,
				LedgerEntrySide.DEBIT, "250.00",
				systemBalanceBefore.subtract(new BigDecimal("250.00")));
		assertLedgerEntry(originalEntries.get(1), accounts.accountId(),
				LedgerEntrySide.CREDIT, "250.00", new BigDecimal("250.00"));
		BankTransaction original = transactionRepository.findById(deposit.id()).orElseThrow();
		assertEquals(TransactionType.DEPOSIT, original.getType());
		assertEquals(TransactionStatus.SUCCESS, original.getStatus());
		assertEquals(systemId, original.getSourceAccount().getId());
		assertEquals(accounts.accountId(), original.getDestinationAccount().getId());
		assertMoney("250.00", original.getAmount());
		assertNull(original.getReversesTransactionId());
		assertEquals(deposit.id(), transactionRepository.findById(reversal.id())
				.orElseThrow().getReversesTransactionId());
	}

	@Test
	void withdrawalAndTransferReversalsUseSwappedAccountsAndRestoreBalances() {
		TestAccounts accounts = createTestAccounts();
		UUID systemId = systemAccountId();
		BigDecimal systemBalanceBefore = balance(systemId);
		UUID destinationAccountId = createAdditionalAccount(accounts);

		transactionService.deposit(accounts.customerUserId(),
				request(accounts.accountId(), "400.00", "reversal-funding"));
		TransactionResponse withdrawal = transactionService.withdraw(
				accounts.customerUserId(),
				request(accounts.accountId(), "125.00", "reversal-withdrawal"));
		TransactionResponse withdrawalReversal = transactionService.reverse(
				accounts.customerUserId(),
				withdrawal.id(),
				reversalRequest("Withdrawal correction", "reverse-withdrawal"));
		assertEquals(systemId, withdrawalReversal.sourceAccountId());
		assertEquals(accounts.accountId(), withdrawalReversal.destinationAccountId());
		assertMoney("400.00", balance(accounts.accountId()));
		assertMoney(systemBalanceBefore.subtract(new BigDecimal("400.00")), balance(systemId));
		List<LedgerEntry> withdrawalReversalEntries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(
						withdrawalReversal.id());
		assertEquals(2, withdrawalReversalEntries.size());
		assertLedgerEntry(withdrawalReversalEntries.get(0), systemId,
				LedgerEntrySide.DEBIT, "125.00",
				systemBalanceBefore.subtract(new BigDecimal("400.00")));
		assertLedgerEntry(withdrawalReversalEntries.get(1), accounts.accountId(),
				LedgerEntrySide.CREDIT, "125.00", new BigDecimal("400.00"));

		TransactionResponse transfer = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.accountId(), destinationAccountId,
						"75.00", "reversal-transfer"));
		TransactionResponse transferReversal = transactionService.reverse(
				accounts.customerUserId(),
				transfer.id(),
				reversalRequest("Transfer correction", "reverse-transfer"));
		checkDeferredConstraints();

		assertEquals(destinationAccountId, transferReversal.sourceAccountId());
		assertEquals(accounts.accountId(), transferReversal.destinationAccountId());
		assertMoney("400.00", balance(accounts.accountId()));
		assertMoney("0.00", balance(destinationAccountId));
		List<LedgerEntry> transferReversalEntries =
				ledgerEntryRepository.findByTransaction_IdOrderByIdAsc(
						transferReversal.id());
		assertEquals(2, transferReversalEntries.size());
		assertLedgerEntry(transferReversalEntries.get(0), destinationAccountId,
				LedgerEntrySide.DEBIT, "75.00", new BigDecimal("0.00"));
		assertLedgerEntry(transferReversalEntries.get(1), accounts.accountId(),
				LedgerEntrySide.CREDIT, "75.00", new BigDecimal("400.00"));
	}

	@Test
	void reversalReplaysIdempotentlyAndRejectsIneligibleOrUnauthorizedRequests() {
		TestAccounts accounts = createTestAccounts();
		TestAccounts anotherCustomer = createTestAccounts();
		TransactionResponse deposit = transactionService.deposit(
				anotherCustomer.customerUserId(),
				request(anotherCustomer.accountId(), "40.00", "foreign-reversal-funding"));

		assertThrows(TransactionNotFoundException.class,
				() -> transactionService.reverse(
						accounts.customerUserId(),
						deposit.id(),
						reversalRequest("Unauthorized", "foreign-reversal")));
		assertThrows(org.springframework.security.access.AccessDeniedException.class,
				() -> transactionService.reverse(
						accounts.adminUserId(),
						deposit.id(),
						reversalRequest("Admin attempt", "admin-reversal")));

		TransactionResponse customerDeposit = transactionService.deposit(
				accounts.customerUserId(),
				request(accounts.accountId(), "40.00", "owned-reversal-funding"));
		ReverseTransactionRequest reversalRequest =
				reversalRequest("Correction", "reversal-idempotency");
		TransactionResponse reversal = transactionService.reverse(
				accounts.customerUserId(), customerDeposit.id(), reversalRequest);
		TransactionResponse replay = transactionService.reverse(
				accounts.customerUserId(), customerDeposit.id(), reversalRequest);
		checkDeferredConstraints();

		assertEquals(reversal.id(), replay.id());
		assertEquals(1, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
				accounts.customerUserId(), "reversal-idempotency"));
		assertEquals(2, ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(reversal.id()).size());
		assertThrows(IdempotencyKeyReuseException.class,
				() -> transactionService.reverse(
						accounts.customerUserId(),
						customerDeposit.id(),
						reversalRequest("Different description", "reversal-idempotency")));
		assertThrows(InvalidTransactionStateException.class,
				() -> transactionService.reverse(
						accounts.customerUserId(),
						customerDeposit.id(),
						reversalRequest("Second reversal", "second-reversal")));
		assertThrows(InvalidTransactionStateException.class,
				() -> transactionService.reverse(
						accounts.customerUserId(),
						reversal.id(),
						reversalRequest("Reverse a reversal", "reverse-reversal")));
	}

	@Test
	void reversalRejectsInsufficientOrInactiveAccountWithoutLedgerEntries() {
		TestAccounts accounts = createTestAccounts();
		UUID destinationAccountId = createAdditionalAccount(accounts);
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.accountId(), "80.00", "reversal-spend-funding"));
		TransactionResponse transfer = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.accountId(), destinationAccountId,
						"30.00", "reversal-spend-transfer"));
		transactionService.withdraw(accounts.customerUserId(),
				request(destinationAccountId, "30.00", "reversal-spend-destination"));
		BigDecimal sourceBefore = balance(accounts.accountId());
		BigDecimal destinationBefore = balance(destinationAccountId);

		TransactionResponse insufficient = transactionService.reverse(
				accounts.customerUserId(),
				transfer.id(),
				reversalRequest("Insufficient funds", "reversal-insufficient"));

		assertEquals(TransactionStatus.REJECTED, insufficient.status());
		assertEquals("INSUFFICIENT_FUNDS", insufficient.failureCode());
		assertMoney(sourceBefore, balance(accounts.accountId()));
		assertMoney(destinationBefore, balance(destinationAccountId));
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(insufficient.id()).isEmpty());

		UUID inactiveAccountId = createAdditionalAccount(accounts);
		TransactionResponse deposit = transactionService.deposit(
				accounts.customerUserId(),
				request(inactiveAccountId, "10.00", "reversal-inactive-funding"));
		accountService.freezeAccount(accounts.adminUserId(), inactiveAccountId);
		BigDecimal inactiveBalanceBefore = balance(inactiveAccountId);
		TransactionResponse inactive = transactionService.reverse(
				accounts.customerUserId(),
				deposit.id(),
				reversalRequest("Inactive account", "reversal-inactive"));
		checkDeferredConstraints();

		assertEquals(TransactionStatus.REJECTED, inactive.status());
		assertEquals("ACCOUNT_NOT_ACTIVE", inactive.failureCode());
		assertMoney(inactiveBalanceBefore, balance(inactiveAccountId));
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(inactive.id()).isEmpty());
	}

	@Test
	void unsuccessfulTransactionCannotBeReversed() {
		TestAccounts accounts = createTestAccounts();
		TransactionResponse rejected = transactionService.withdraw(
				accounts.customerUserId(),
				request(accounts.accountId(), "10.00", "reversal-rejected-original"));

		assertEquals(TransactionStatus.REJECTED, rejected.status());
		assertThrows(InvalidTransactionStateException.class,
				() -> transactionService.reverse(
						accounts.customerUserId(),
						rejected.id(),
						reversalRequest("Rejected transaction", "reverse-rejected")));
	}

	@Test
	void successfulTransactionCannotHaveTwoActiveReversalsInDatabase() {
		TestAccounts accounts = createTestAccounts();
		TransactionResponse deposit = transactionService.deposit(
				accounts.customerUserId(),
				request(accounts.accountId(), "25.00", "unique-reversal-funding"));
		transactionService.reverse(
				accounts.customerUserId(),
				deposit.id(),
				reversalRequest("First reversal", "unique-reversal-first"));
		checkDeferredConstraints();

		BankTransaction original = transactionRepository.findById(deposit.id()).orElseThrow();
		Account source = accountRepository.findById(original.getDestinationAccount().getId())
				.orElseThrow();
		Account destination = accountRepository.findById(original.getSourceAccount().getId())
				.orElseThrow();
		AppUser user = appUserRepository.findById(accounts.customerUserId()).orElseThrow();
		assertThrows(DataIntegrityViolationException.class,
				() -> transactionRepository.saveAndFlush(new BankTransaction(
						TransactionType.REVERSAL,
						original.getAmount(),
						original.getCurrency(),
						source,
						destination,
						"Duplicate reversal",
						user,
						"unique-reversal-duplicate",
						"a".repeat(64),
						original.getId())));
	}

	@Test
	void transferInsufficientFundsIsRejectedWithoutLedgerEntries() {
		TestAccounts accounts = createTestAccounts();
		UUID destinationAccountId = createAdditionalAccount(accounts);

		TransactionResponse transfer = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.accountId(), destinationAccountId,
						"1.00", "transfer-insufficient"));
		checkDeferredConstraints();

		assertEquals(TransactionStatus.REJECTED, transfer.status());
		assertEquals("INSUFFICIENT_FUNDS", transfer.failureCode());
		assertMoney("0.00", balance(accounts.accountId()));
		assertMoney("0.00", balance(destinationAccountId));
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(transfer.id()).isEmpty());
	}

	@Test
	void transferIdempotencyReturnsTheOriginalTransactionAndRejectsChangedRequests() {
		TestAccounts accounts = createTestAccounts();
		UUID destinationAccountId = createAdditionalAccount(accounts);
		transactionService.deposit(accounts.customerUserId(),
				request(accounts.accountId(), "100.00", "transfer-idempotency-funding"));
		TransferRequest request = transferRequest(
				accounts.accountId(), destinationAccountId, "30.00", "transfer-idempotent");

		TransactionResponse original =
				transactionService.transfer(accounts.customerUserId(), request);
		TransactionResponse replay =
				transactionService.transfer(accounts.customerUserId(), request);
		checkDeferredConstraints();

		assertEquals(original.id(), replay.id());
		assertEquals(TransactionType.TRANSFER, replay.type());
		assertMoney("70.00", balance(accounts.accountId()));
		assertMoney("30.00", balance(destinationAccountId));
		assertEquals(2, ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(original.id()).size());
		assertThrows(IdempotencyKeyReuseException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.accountId(), destinationAccountId,
								"31.00", "transfer-idempotent")));
		assertMoney("70.00", balance(accounts.accountId()));
	}

	@Test
	void transferValidationRejectsInvalidAccountsCurrencyAndAmounts() {
		TestAccounts accounts = createTestAccounts();
		UUID destinationAccountId = createAdditionalAccount(accounts);
		UUID differentCurrencyAccountId = createAdditionalAccount(accounts, "USD");

		assertThrows(InvalidTransactionRequestException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.accountId(), accounts.accountId(),
								"1.00", "transfer-same-account")));
		assertThrows(InvalidTransactionRequestException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.accountId(), destinationAccountId,
								"1.001", "transfer-precision")));
		assertThrows(InvalidTransactionRequestException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.accountId(), differentCurrencyAccountId,
								"1.00", "transfer-currency")));
		assertThrows(InvalidTransactionRequestException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.accountId(), destinationAccountId,
								"0.00", "transfer-zero")));
		assertThrows(InvalidTransactionRequestException.class,
				() -> transactionService.transfer(
						accounts.customerUserId(),
						transferRequest(accounts.accountId(), destinationAccountId,
								"-1.00", "transfer-negative")));
	}

	@Test
	void customerCannotTransferFromAnotherCustomersAccount() {
		TestAccounts customer = createTestAccounts();
		TestAccounts anotherCustomer = createTestAccounts();

		assertThrows(AccountNotFoundException.class,
				() -> transactionService.transfer(
						customer.customerUserId(),
						transferRequest(customer.accountId(), anotherCustomer.accountId(),
								"1.00", "transfer-foreign-account")));
	}

	@Test
	void identicalIdempotentReplayDoesNotPostTwice() {
		TestAccounts accounts = createTestAccounts();
		TransactionRequest request =
				request(accounts.accountId(), "35.00", "postgres-idempotency");
		TransactionResponse original =
				transactionService.deposit(accounts.customerUserId(), request);
		TransactionResponse replay =
				transactionService.deposit(accounts.customerUserId(), request);
		checkDeferredConstraints();

		assertEquals(original.id(), replay.id());
		assertEquals(original.referenceNumber(), replay.referenceNumber());
		assertMoney("35.00", balance(accounts.accountId()));
		assertEquals(2, ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(original.id()).size());
	}

	@Test
	void insufficientFundsRejectionHasNoLedgerEntries() {
		TestAccounts accounts = createTestAccounts();
		TransactionResponse rejected = transactionService.withdraw(
				accounts.customerUserId(),
				request(accounts.accountId(), "1.00", "postgres-insufficient"));
		checkDeferredConstraints();

		assertEquals(TransactionStatus.REJECTED, rejected.status());
		assertEquals("INSUFFICIENT_FUNDS", rejected.failureCode());
		assertMoney("0.00", balance(accounts.accountId()));
		assertTrue(ledgerEntryRepository
				.findByTransaction_IdOrderByIdAsc(rejected.id()).isEmpty());
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void technicalFailureRollsBackPendingTransactionAndBalanceUpdates() {
		TestAccounts accounts = createTestAccounts();
		UUID systemId = systemAccountId();
		BigDecimal systemBalanceBefore = balance(systemId);
		long ledgerCountBefore = ledgerEntryRepository.count();
		doThrow(new DataIntegrityViolationException("simulated ledger failure"))
				.when(ledgerEntryRepository).saveAllAndFlush(anyIterable());

		try {
			assertThrows(
					DataIntegrityViolationException.class,
					() -> transactionService.deposit(
							accounts.customerUserId(),
							request(accounts.accountId(), "25.00", "postgres-rollback")));

			assertMoney("0.00", balance(accounts.accountId()));
			assertMoney(systemBalanceBefore, balance(systemId));
			assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
					accounts.customerUserId(), "postgres-rollback"));
			assertEquals(ledgerCountBefore, ledgerEntryRepository.count());
		} finally {
			accountRepository.deleteById(accounts.accountId());
			appUserRepository.deleteById(accounts.customerUserId());
			appUserRepository.deleteById(accounts.adminUserId());
			customerRepository.deleteById(accounts.customerId());
		}
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void transferFailureRollsBackTransactionBalancesAndLedger() {
		TestAccounts accounts = createTestAccounts();
		UUID destinationAccountId = createAdditionalAccount(accounts);
		jdbcTemplate.update(
				"UPDATE accounts SET balance = 100.00 WHERE id = ?",
				accounts.accountId());
		BigDecimal sourceBalanceBefore = balance(accounts.accountId());
		BigDecimal destinationBalanceBefore = balance(destinationAccountId);
		long ledgerCountBefore = ledgerEntryRepository.count();
		doThrow(new DataIntegrityViolationException("simulated ledger failure"))
				.when(ledgerEntryRepository).saveAllAndFlush(anyIterable());

		try {
			assertThrows(
					DataIntegrityViolationException.class,
					() -> transactionService.transfer(
							accounts.customerUserId(),
							transferRequest(accounts.accountId(), destinationAccountId,
									"25.00", "transfer-rollback")));

			assertMoney(sourceBalanceBefore, balance(accounts.accountId()));
			assertMoney(destinationBalanceBefore, balance(destinationAccountId));
			assertEquals(0, transactionRepository.countByInitiatedByUser_IdAndIdempotencyKey(
					accounts.customerUserId(), "transfer-rollback"));
			assertEquals(ledgerCountBefore, ledgerEntryRepository.count());
		} finally {
			accountRepository.deleteById(accounts.accountId());
			accountRepository.deleteById(destinationAccountId);
			appUserRepository.deleteById(accounts.customerUserId());
			appUserRepository.deleteById(accounts.adminUserId());
			customerRepository.deleteById(accounts.customerId());
		}
	}

	private TestAccounts createTestAccounts() {
		CustomerResponse customer = customerService.createCustomer(new CreateCustomerRequest(
				"Test", "Customer", "postgres-transaction-" + UUID.randomUUID() + "@example.test",
				"+14155552671", LocalDate.of(1990, 12, 10), null, null,
				"Test City", null, "10000", "US"));
		String passwordHash = passwordEncoder.encode(PASSWORD);
		Role adminRole = roleRepository.findById("ADMIN").orElseThrow();
		Role customerRole = roleRepository.findById("CUSTOMER").orElseThrow();
		AppUser admin = appUserRepository.saveAndFlush(new AppUser(
				null, "postgres-admin-" + UUID.randomUUID(), passwordHash, adminRole));
		Customer customerEntity = customerRepository.findById(customer.id()).orElseThrow();
		AppUser user = appUserRepository.saveAndFlush(new AppUser(
				customerEntity,
				"postgres-customer-" + UUID.randomUUID(),
				passwordHash,
				customerRole));
		AccountResponse account = accountService.createAccount(
				admin.getId(),
				new CreateAccountRequest(customer.id(), AccountType.SAVINGS, "INR"));
		return new TestAccounts(
				admin.getId(), customer.id(), user.getId(), account.id());
	}

	private UUID systemAccountId() {
		return jdbcTemplate.queryForObject(
				"""
				SELECT id
				FROM accounts
				WHERE account_type_code = 'SYSTEM' AND currency = 'INR'
				ORDER BY id
				LIMIT 1
				""",
				UUID.class);
	}

	private UUID createAdditionalAccount(TestAccounts accounts) {
		return createAdditionalAccount(accounts, "INR");
	}

	private UUID createAdditionalAccount(TestAccounts accounts, String currency) {
		AccountResponse account = accountService.createAccount(
				accounts.adminUserId(),
				new CreateAccountRequest(accounts.customerId(), AccountType.SAVINGS, currency));
		return account.id();
	}

	private BigDecimal balance(UUID accountId) {
		return jdbcTemplate.queryForObject(
				"SELECT balance FROM accounts WHERE id = ?",
				BigDecimal.class,
				accountId);
	}

	private TransactionRequest request(UUID accountId, String amount, String key) {
		return new TransactionRequest(accountId, new BigDecimal(amount), null, key);
	}

	private TransferRequest transferRequest(
			UUID sourceAccountId,
			UUID destinationAccountId,
			String amount,
			String key) {
		return new TransferRequest(
				sourceAccountId, destinationAccountId, new BigDecimal(amount), null, key);
	}

	private ReverseTransactionRequest reversalRequest(String description, String key) {
		return new ReverseTransactionRequest(description, key);
	}

	private void checkDeferredConstraints() {
		jdbcTemplate.execute("SET CONSTRAINTS ALL IMMEDIATE");
	}

	private void assertLedgerEntry(
			LedgerEntry entry,
			UUID accountId,
			LedgerEntrySide side,
			String amount) {
		assertEquals(accountId, entry.getAccount().getId());
		assertEquals(side, entry.getSide());
		assertMoney(amount, entry.getAmount());
	}

	private void assertLedgerEntry(
			LedgerEntry entry,
			UUID accountId,
			LedgerEntrySide side,
			String amount,
			BigDecimal balanceAfter) {
		assertLedgerEntry(entry, accountId, side, amount);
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
			UUID customerId,
			UUID customerUserId,
			UUID accountId) {
	}
}
