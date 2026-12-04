package banking_transaction_management_system.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.AccountResponse;
import banking_transaction_management_system.dto.CreateAccountRequest;
import banking_transaction_management_system.dto.CreateCustomerRequest;
import banking_transaction_management_system.dto.CustomerResponse;
import banking_transaction_management_system.dto.TransactionDetailsResponse;
import banking_transaction_management_system.dto.TransactionHistoryItem;
import banking_transaction_management_system.dto.TransactionRequest;
import banking_transaction_management_system.dto.TransactionResponse;
import banking_transaction_management_system.dto.TransferRequest;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.entity.Role;
import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.entity.TransactionType;
import banking_transaction_management_system.exception.AccountNotFoundException;
import banking_transaction_management_system.exception.InvalidTransactionRequestException;
import banking_transaction_management_system.exception.TransactionNotFoundException;
import banking_transaction_management_system.repository.AccountRepository;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.repository.CustomerRepository;
import banking_transaction_management_system.repository.RoleRepository;

@SpringBootTest
@Transactional
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@EnabledIfEnvironmentVariable(named = "BTMS_DB_URL", matches = "jdbc:postgresql:.+")
class TransactionHistoryPostgresTest {

	private static final String PASSWORD = "history-test-password";

	@Autowired
	private TransactionHistoryService transactionHistoryService;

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
	private CustomerRepository customerRepository;

	@Autowired
	private RoleRepository roleRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void accountHistoryIsPagedNewestFirstFilteredAndShowsAccountPerspective() {
		TestAccounts accounts = createTestAccounts("INR");
		TransactionResponse deposit = transactionService.deposit(
				accounts.customerUserId(),
				request(accounts.accountId(), "100.00", "history-deposit"));
		TransactionResponse withdrawal = transactionService.withdraw(
				accounts.customerUserId(),
				request(accounts.accountId(), "25.00", "history-withdrawal"));
		TransactionResponse transfer = transactionService.transfer(
				accounts.customerUserId(),
				transferRequest(accounts.accountId(), accounts.destinationAccountId(),
						"10.00", "history-transfer"));
		TransactionResponse rejected = transactionService.withdraw(
				accounts.customerUserId(),
				request(accounts.accountId(), "1000.00", "history-rejected"));
		checkDeferredConstraints();

		Page<TransactionHistoryItem> all = history(
				accounts.customerUserId(), accounts.accountId(), null, null,
				null, null, 0, 20);
		assertEquals(4, all.getTotalElements());
		assertEquals(4, all.getContent().stream()
				.map(TransactionHistoryItem::transactionId).distinct().count());
		assertNewestFirst(all.getContent());

		TransactionHistoryItem depositItem = find(all, deposit.id());
		assertNull(depositItem.debit());
		assertMoney("100.00", depositItem.credit());
		TransactionHistoryItem withdrawalItem = find(all, withdrawal.id());
		assertMoney("25.00", withdrawalItem.debit());
		assertNull(withdrawalItem.credit());
		TransactionHistoryItem transferItem = find(all, transfer.id());
		assertMoney("10.00", transferItem.debit());
		assertNull(transferItem.credit());
		TransactionHistoryItem rejectedItem = find(all, rejected.id());
		assertEquals(TransactionStatus.REJECTED, rejectedItem.status());
		assertNull(rejectedItem.debit());
		assertNull(rejectedItem.credit());

		Page<TransactionHistoryItem> firstPage = history(
				accounts.customerUserId(), accounts.accountId(), null, null,
				null, null, 0, 1);
		Page<TransactionHistoryItem> secondPage = history(
				accounts.customerUserId(), accounts.accountId(), null, null,
				null, null, 1, 1);
		assertEquals(4, firstPage.getTotalElements());
		assertEquals(all.getContent().get(0).transactionId(),
				firstPage.getContent().get(0).transactionId());
		assertEquals(all.getContent().get(1).transactionId(),
				secondPage.getContent().get(0).transactionId());

		Page<TransactionHistoryItem> transferFilter = history(
				accounts.customerUserId(), accounts.accountId(),
				LocalDate.now(ZoneOffset.UTC), LocalDate.now(ZoneOffset.UTC),
				TransactionType.TRANSFER, TransactionStatus.SUCCESS, 0, 20);
		assertEquals(List.of(transfer.id()),
				transferFilter.getContent().stream()
						.map(TransactionHistoryItem::transactionId)
						.toList());
		Page<TransactionHistoryItem> rejectedFilter = history(
				accounts.customerUserId(), accounts.accountId(), null, null,
				TransactionType.WITHDRAWAL, TransactionStatus.REJECTED, 0, 20);
		assertEquals(List.of(rejected.id()),
				rejectedFilter.getContent().stream()
						.map(TransactionHistoryItem::transactionId)
						.toList());
	}

	@Test
	void emptyHistoryAndInvalidFiltersAreHandled() {
		TestAccounts accounts = createTestAccounts("INR");
		Page<TransactionHistoryItem> empty = history(
				accounts.customerUserId(), accounts.accountId(), null, null,
				null, null, 0, 20);
		assertTrue(empty.isEmpty());
		assertEquals(0, empty.getTotalElements());

		assertThrows(InvalidTransactionRequestException.class,
				() -> history(accounts.customerUserId(), accounts.accountId(),
						LocalDate.now().plusDays(1), LocalDate.now(),
						null, null, 0, 20));
		assertThrows(InvalidTransactionRequestException.class,
				() -> history(accounts.customerUserId(), accounts.accountId(),
						null, null, null, null, -1, 20));
		assertThrows(InvalidTransactionRequestException.class,
				() -> history(accounts.customerUserId(), accounts.accountId(),
						null, null, null, null, 0, 101));
	}

	@Test
	void transactionDetailsAreVisibleOnlyToOwnersAndAdministrators() {
		TestAccounts owner = createTestAccounts("INR");
		TransactionResponse transaction = transactionService.deposit(
				owner.customerUserId(),
				request(owner.accountId(), "50.00", "history-details"));
		checkDeferredConstraints();

		TransactionDetailsResponse details =
				transactionHistoryService.getTransactionDetails(
						owner.customerUserId(), transaction.id());
		assertEquals(transaction.id(), details.transactionId());
		assertEquals(TransactionType.DEPOSIT, details.type());
		assertEquals(owner.accountId(), details.destinationAccountId());
		assertEquals(TransactionStatus.SUCCESS, details.status());
		assertEquals(transaction.createdAt(), details.createdAt());
		assertTrue(details.updatedAt() != null);

		TestAccounts anotherCustomer = createTestAccounts("INR");
		assertThrows(TransactionNotFoundException.class,
				() -> transactionHistoryService.getTransactionDetails(
						anotherCustomer.customerUserId(), transaction.id()));
		assertEquals(transaction.id(),
				transactionHistoryService.getTransactionDetails(
						owner.adminUserId(), transaction.id()).transactionId());
		assertEquals(1, history(
				owner.adminUserId(), owner.accountId(), null, null,
				null, null, 0, 20).getTotalElements());
		assertThrows(TransactionNotFoundException.class,
				() -> transactionHistoryService.getTransactionDetails(
						owner.customerUserId(), UUID.randomUUID()));
	}

	@Test
	void systemAccountsAreExcludedFromHistoryAndStatement() {
		TestAccounts accounts = createTestAccounts("INR");
		UUID systemAccountId = systemAccountId("INR");

		assertThrows(AccountNotFoundException.class,
				() -> history(accounts.customerUserId(), systemAccountId, null, null,
						null, null, 0, 20));
		assertThrows(AccountNotFoundException.class,
				() -> transactionHistoryService.getAccountStatement(
						accounts.adminUserId(), systemAccountId, null, null));
	}

	@Test
	void statementEscapesCsvAndPreventsFormulaInjection() {
		TestAccounts accounts = createTestAccounts("INR");
		String description = " =HYPERLINK(\"x\") ,\nnext line";
		transactionService.deposit(
				accounts.customerUserId(),
				new TransactionRequest(
						accounts.accountId(),
						new BigDecimal("25.00"),
						description,
						"statement-csv"));
		checkDeferredConstraints();

		String csv = new String(
				transactionHistoryService.getAccountStatement(
						accounts.customerUserId(), accounts.accountId(),
						LocalDate.now(ZoneOffset.UTC), LocalDate.now(ZoneOffset.UTC)),
				StandardCharsets.UTF_8);
		assertTrue(csv.startsWith(
				"Transaction ID,Date and time,Transaction type,Description,Debit,Credit,"
						+ "Currency,Transaction status\r\n"));
		assertTrue(csv.contains("\"' =HYPERLINK(\"\"x\"\") ,\nnext line\""));
		assertTrue(csv.contains(",\"\",\"25.00\",\"INR\",\"SUCCESS\"\r\n"));

		String noRows = new String(
				transactionHistoryService.getAccountStatement(
						accounts.customerUserId(), accounts.accountId(),
						LocalDate.now(ZoneOffset.UTC).minusDays(1),
						LocalDate.now(ZoneOffset.UTC).minusDays(1)),
				StandardCharsets.UTF_8);
		assertEquals(1, noRows.split("\r\n", -1).length - 1);

		TestAccounts anotherCustomer = createTestAccounts("INR");
		assertThrows(AccountNotFoundException.class,
				() -> transactionHistoryService.getAccountStatement(
						anotherCustomer.customerUserId(), accounts.accountId(), null, null));
		assertTrue(new String(
				transactionHistoryService.getAccountStatement(
						accounts.adminUserId(), accounts.accountId(), null, null),
				StandardCharsets.UTF_8).contains("25.00"));
	}

	private Page<TransactionHistoryItem> history(
			UUID userId,
			UUID accountId,
			LocalDate fromDate,
			LocalDate toDate,
			TransactionType type,
			TransactionStatus status,
			int page,
			int size) {
		return transactionHistoryService.getAccountHistory(
				userId, accountId, fromDate, toDate, type, status, page, size);
	}

	private TestAccounts createTestAccounts(String currency) {
		CustomerResponse customer = customerService.createCustomer(new CreateCustomerRequest(
				"History", "Customer", "history-" + UUID.randomUUID() + "@example.test",
				"+14155552671", LocalDate.of(1990, 12, 10), null, null,
				"Test City", null, "10000", "US"));
		String passwordHash = passwordEncoder.encode(PASSWORD);
		Role adminRole = roleRepository.findById("ADMIN").orElseThrow();
		Role customerRole = roleRepository.findById("CUSTOMER").orElseThrow();
		AppUser admin = appUserRepository.saveAndFlush(new AppUser(
				null, "history-admin-" + UUID.randomUUID(), passwordHash, adminRole));
		var customerEntity = customerRepository.findById(customer.id()).orElseThrow();
		AppUser user = appUserRepository.saveAndFlush(new AppUser(
				customerEntity,
				"history-customer-" + UUID.randomUUID(),
				passwordHash,
				customerRole));
		AccountResponse source = accountService.createAccount(
				admin.getId(),
				new CreateAccountRequest(customer.id(), AccountType.SAVINGS, currency));
		AccountResponse destination = accountService.createAccount(
				admin.getId(),
				new CreateAccountRequest(customer.id(), AccountType.CURRENT, currency));
		return new TestAccounts(
				admin.getId(), user.getId(), source.id(), destination.id());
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

	private void checkDeferredConstraints() {
		jdbcTemplate.execute("SET CONSTRAINTS ALL IMMEDIATE");
	}

	private TransactionHistoryItem find(
			Page<TransactionHistoryItem> page,
			UUID transactionId) {
		return page.getContent().stream()
				.filter(item -> item.transactionId().equals(transactionId))
				.findFirst()
				.orElseThrow();
	}

	private void assertNewestFirst(List<TransactionHistoryItem> items) {
		for (int index = 1; index < items.size(); index++) {
			TransactionHistoryItem previous = items.get(index - 1);
			TransactionHistoryItem current = items.get(index);
			assertTrue(!previous.createdAt().isBefore(current.createdAt()));
		}
	}

	private void assertMoney(String expected, BigDecimal actual) {
		assertEquals(0, new BigDecimal(expected).compareTo(actual));
	}

	private record TestAccounts(
			UUID adminUserId,
			UUID customerUserId,
			UUID accountId,
			UUID destinationAccountId) {
	}
}
