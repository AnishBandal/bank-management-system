package banking_transaction_management_system.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.AccountResponse;
import banking_transaction_management_system.dto.CreateAccountRequest;
import banking_transaction_management_system.dto.CreateCustomerRequest;
import banking_transaction_management_system.dto.CustomerResponse;
import banking_transaction_management_system.entity.AccountStatus;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.entity.Customer;
import banking_transaction_management_system.entity.CustomerStatus;
import banking_transaction_management_system.entity.Role;
import banking_transaction_management_system.exception.AccountNotFoundException;
import banking_transaction_management_system.exception.CustomerNotActiveException;
import banking_transaction_management_system.exception.CustomerNotFoundException;
import banking_transaction_management_system.exception.InvalidAccountRequestException;
import banking_transaction_management_system.exception.InvalidAccountStateException;
import banking_transaction_management_system.repository.AccountRepository;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.repository.CustomerRepository;
import banking_transaction_management_system.repository.RoleRepository;

@SpringBootTest
@Transactional
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@EnabledIfEnvironmentVariable(named = "BTMS_DB_URL", matches = "jdbc:postgresql:.+")
class AccountServiceIntegrationTest {

	@Autowired
	private AccountService accountService;

	@Autowired
	private CustomerService customerService;

	@Autowired
	private AccountRepository accountRepository;

	@Autowired
	private CustomerRepository customerRepository;

	@Autowired
	private AppUserRepository appUserRepository;

	@Autowired
	private RoleRepository roleRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@PersistenceContext
	private EntityManager entityManager;

	private String testPasswordHash;

	@BeforeEach
	void prepareTestPasswordHash() {
		testPasswordHash = passwordEncoder.encode("account-module-test-password");
	}

	@Test
	void createsSavingsAndCurrentAccountsWithUniqueNumericNumbers() {
		UUID adminId = createAdmin();
		CustomerResponse customer = createCustomer();

		AccountResponse savings = createAccount(adminId, customer.id(), AccountType.SAVINGS);
		AccountResponse current = createAccount(adminId, customer.id(), AccountType.CURRENT);

		assertEquals(AccountType.SAVINGS, savings.accountType());
		assertEquals(AccountType.CURRENT, current.accountType());
		assertEquals(AccountStatus.ACTIVE, savings.status());
		assertEquals(BigDecimal.ZERO, savings.balance());
		assertEquals("INR", savings.currency());
		assertNotNull(savings.openedOn());
		assertTrue(savings.accountNumber().matches("[0-9]{10,18}"));
		assertFalse(savings.accountNumber().startsWith("9000"));
		assertNotEquals(savings.accountNumber(), current.accountNumber());
		assertTrue(accountRepository.existsByAccountNumber(savings.accountNumber()));
		assertEquals(1, jdbcTemplate.queryForObject(
				"""
				SELECT COUNT(*) FROM audit_logs
				WHERE event_type = 'ACCOUNT_CREATED' AND entity_id = ?
				  AND actor_user_id = ?
				""",
				Integer.class,
				savings.id(),
				adminId));
	}

	@Test
	void rejectsUnknownCustomer() {
		assertThrows(CustomerNotFoundException.class,
				() -> accountService.createAccount(
						createAdmin(),
						new CreateAccountRequest(
								UUID.randomUUID(), AccountType.SAVINGS, "INR")));
	}

	@Test
	void rejectsSuspendedAndClosedCustomers() {
		UUID adminId = createAdmin();
		CustomerResponse suspended = createCustomer();
		CustomerResponse closed = createCustomer();
		customerService.updateCustomerStatus(suspended.id(), CustomerStatus.SUSPENDED);
		customerService.updateCustomerStatus(closed.id(), CustomerStatus.CLOSED);

		assertThrows(CustomerNotActiveException.class,
				() -> createAccount(adminId, suspended.id(), AccountType.SAVINGS));
		assertThrows(CustomerNotActiveException.class,
				() -> createAccount(adminId, closed.id(), AccountType.CURRENT));
	}

	@Test
	void rejectsSystemTypeAndCurrencyOutsideSchemaFormat() {
		UUID adminId = createAdmin();
		CustomerResponse customer = createCustomer();

		assertThrows(InvalidAccountRequestException.class,
				() -> accountService.createAccount(adminId,
						new CreateAccountRequest(customer.id(), AccountType.SYSTEM, "INR")));
		assertThrows(InvalidAccountRequestException.class,
				() -> accountService.createAccount(adminId,
						new CreateAccountRequest(customer.id(), AccountType.SAVINGS, "inr")));
	}

	@Test
	void retrievesCustomerAccountByIdAndDoesNotExposeAnotherCustomersAccount() {
		UUID adminId = createAdmin();
		CustomerResponse firstCustomer = createCustomer();
		CustomerResponse secondCustomer = createCustomer();
		AccountResponse firstAccount = createAccount(
				adminId, firstCustomer.id(), AccountType.SAVINGS);
		AccountResponse secondAccount = createAccount(
				adminId, secondCustomer.id(), AccountType.CURRENT);
		UUID firstUserId = createCustomerUser(firstCustomer.id());

		assertEquals(firstAccount.id(),
				accountService.getAccount(firstUserId, firstAccount.id()).id());
		assertThrows(AccountNotFoundException.class,
				() -> accountService.getAccount(firstUserId, secondAccount.id()));
		assertEquals(secondAccount.id(),
				accountService.getAccount(adminId, secondAccount.id()).id());
	}

	@Test
	void listsAccountsWithPaginationAndFiltersOutSystemAccounts() {
		UUID adminId = createAdmin();
		CustomerResponse customer = createCustomer();
		createAccount(adminId, customer.id(), AccountType.SAVINGS);
		createAccount(adminId, customer.id(), AccountType.CURRENT);
		createAccount(adminId, customer.id(), AccountType.SAVINGS);

		var firstPage = accountService.getAccounts(
				adminId, customer.id(), null, null, 0, 2);
		var secondPage = accountService.getAccounts(
				adminId, customer.id(), null, null, 1, 2);

		assertEquals(3, firstPage.getTotalElements());
		assertEquals(2, firstPage.getContent().size());
		assertEquals(1, secondPage.getContent().size());
		assertTrue(firstPage.getContent().stream()
				.allMatch(account -> !account.accountNumber().startsWith("9000")));
		assertTrue(firstPage.getContent().stream()
				.noneMatch(account -> account.accountType() == AccountType.SYSTEM));
		assertEquals(2, accountService.getAccounts(
				adminId, customer.id(), AccountType.SAVINGS, AccountStatus.ACTIVE, 0, 20)
				.getTotalElements());
		assertTrue(accountService.getCustomerAccounts(
				adminId, customer.id(), null, null, 0, 20).getContent().stream()
				.noneMatch(account -> account.accountType() == AccountType.SYSTEM));
	}

	@Test
	void customerCanListOnlyOwnedAccountsAndAdminCanListAnyCustomer() {
		UUID adminId = createAdmin();
		CustomerResponse firstCustomer = createCustomer();
		CustomerResponse secondCustomer = createCustomer();
		UUID customerUserId = createCustomerUser(firstCustomer.id());
		AccountResponse firstAccount = createAccount(
				adminId, firstCustomer.id(), AccountType.SAVINGS);
		AccountResponse secondAccount = createAccount(
				adminId, secondCustomer.id(), AccountType.CURRENT);

		var ownAccounts = accountService.getCustomerAccounts(
				customerUserId, firstCustomer.id(), null, null, 0, 20);
		assertEquals(1, ownAccounts.getTotalElements());
		assertEquals(firstAccount.id(), ownAccounts.getContent().getFirst().id());
		assertThrows(AccessDeniedException.class,
				() -> accountService.getCustomerAccounts(
						customerUserId, secondCustomer.id(), null, null, 0, 20));
		assertEquals(secondAccount.id(), accountService.getCustomerAccounts(
				adminId, secondCustomer.id(), null, null, 0, 20)
				.getContent().getFirst().id());
	}

	@Test
	void systemAccountIsNeverReturnedByAccountId() {
		UUID adminId = createAdmin();
		UUID systemAccountId = jdbcTemplate.queryForObject(
				"""
				SELECT id
				FROM accounts
				WHERE account_type_code = 'SYSTEM' AND customer_id IS NULL
				ORDER BY account_number
				LIMIT 1
				""",
				UUID.class);

		assertThrows(AccountNotFoundException.class,
				() -> accountService.getAccount(adminId, systemAccountId));
	}

	@Test
	void freezesAndReactivatesAccountWithoutChangingBalance() {
		UUID adminId = createAdmin();
		CustomerResponse customer = createCustomer();
		AccountResponse created = createAccount(adminId, customer.id(), AccountType.SAVINGS);

		AccountResponse frozen = accountService.freezeAccount(adminId, created.id());
		AccountResponse active = accountService.activateAccount(adminId, created.id());

		assertEquals(AccountStatus.FROZEN, frozen.status());
		assertEquals(AccountStatus.ACTIVE, active.status());
		assertEquals(BigDecimal.ZERO, frozen.balance());
		assertEquals(created.balance(), active.balance());
		assertTrue(frozen.updatedAt().isAfter(created.updatedAt()));
	}

	@Test
	void reactivatesInactiveAccount() {
		UUID adminId = createAdmin();
		CustomerResponse customer = createCustomer();
		AccountResponse created = createAccount(adminId, customer.id(), AccountType.CURRENT);
		jdbcTemplate.update(
				"UPDATE accounts SET status = 'INACTIVE' WHERE id = ?", created.id());
		entityManager.clear();

		assertEquals(AccountStatus.ACTIVE,
				accountService.activateAccount(adminId, created.id()).status());
	}

	@Test
	void closedAccountCannotBeReactivated() {
		UUID adminId = createAdmin();
		CustomerResponse customer = createCustomer();
		AccountResponse created = createAccount(adminId, customer.id(), AccountType.SAVINGS);
		AccountResponse closed = accountService.closeAccount(adminId, created.id());

		assertEquals(AccountStatus.CLOSED, closed.status());
		assertThrows(InvalidAccountStateException.class,
				() -> accountService.activateAccount(adminId, created.id()));
	}

	@Test
	void closesZeroBalanceAccountAndSetsClosedTimestamp() {
		UUID adminId = createAdmin();
		CustomerResponse customer = createCustomer();
		AccountResponse created = createAccount(adminId, customer.id(), AccountType.CURRENT);

		AccountResponse closed = accountService.closeAccount(adminId, created.id());

		assertEquals(AccountStatus.CLOSED, closed.status());
		assertEquals(BigDecimal.ZERO, closed.balance());
		assertNotNull(closed.closedAt());
		assertTrue(closed.updatedAt().isAfter(created.updatedAt()));
	}

	@Test
	void rejectsClosingNonZeroBalanceAccount() {
		UUID adminId = createAdmin();
		CustomerResponse customer = createCustomer();
		AccountResponse created = createAccount(adminId, customer.id(), AccountType.SAVINGS);
		jdbcTemplate.update(
				"UPDATE accounts SET balance = ? WHERE id = ?",
				new BigDecimal("25.00"), created.id());
		entityManager.clear();

		assertThrows(InvalidAccountStateException.class,
				() -> accountService.closeAccount(adminId, created.id()));
	}

	@Test
	void customerCannotPerformAdministrativeAccountActions() {
		UUID adminId = createAdmin();
		CustomerResponse customer = createCustomer();
		UUID customerUserId = createCustomerUser(customer.id());
		AccountResponse account = createAccount(
				adminId, customer.id(), AccountType.SAVINGS);

		assertThrows(AccessDeniedException.class,
				() -> accountService.createAccount(customerUserId,
						new CreateAccountRequest(
								customer.id(), AccountType.SAVINGS, "INR")));
		assertThrows(AccessDeniedException.class,
				() -> accountService.freezeAccount(customerUserId, account.id()));
		assertThrows(AccessDeniedException.class,
				() -> accountService.activateAccount(customerUserId, account.id()));
		assertThrows(AccessDeniedException.class,
				() -> accountService.closeAccount(customerUserId, account.id()));
	}

	@Test
	void rejectsSystemAccountTypeAsListFilter() {
		UUID adminId = createAdmin();

		assertThrows(InvalidAccountRequestException.class,
				() -> accountService.getAccounts(
						adminId, null, AccountType.SYSTEM, null, 0, 20));
	}

	private AccountResponse createAccount(
			UUID adminId,
			UUID customerId,
			AccountType accountType) {
		return accountService.createAccount(
				adminId, new CreateAccountRequest(customerId, accountType, "INR"));
	}

	private CustomerResponse createCustomer() {
		return customerService.createCustomer(new CreateCustomerRequest(
				"Ada", "Lovelace", "account-" + UUID.randomUUID() + "@example.test",
				"+14155552671", LocalDate.of(1990, 12, 10), null, null,
				"London", null, "N1", "GB"));
	}

	private UUID createAdmin() {
		Role adminRole = roleRepository.findById("ADMIN").orElseThrow();
		AppUser admin = appUserRepository.saveAndFlush(new AppUser(
				null, "admin-" + UUID.randomUUID(), testPasswordHash, adminRole));
		return admin.getId();
	}

	private UUID createCustomerUser(UUID customerId) {
		Customer customer = customerRepository.findById(customerId).orElseThrow();
		Role customerRole = roleRepository.findById("CUSTOMER").orElseThrow();
		AppUser user = appUserRepository.saveAndFlush(new AppUser(
				customer, "customer-" + UUID.randomUUID(), testPasswordHash, customerRole));
		return user.getId();
	}
}
