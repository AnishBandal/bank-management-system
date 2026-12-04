package banking_transaction_management_system.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.TestPropertySource;

import banking_transaction_management_system.dto.CreateCustomerRequest;
import banking_transaction_management_system.dto.CustomerResponse;
import banking_transaction_management_system.dto.UpdateCustomerRequest;
import banking_transaction_management_system.entity.CustomerStatus;
import banking_transaction_management_system.exception.CustomerNotFoundException;
import banking_transaction_management_system.exception.DuplicateCustomerEmailException;

@SpringBootTest
@Transactional
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@EnabledIfEnvironmentVariable(named = "BTMS_DB_URL", matches = "jdbc:postgresql:.+")
class CustomerServiceIntegrationTest {

	@Autowired
	private CustomerService customerService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void createsAndRetrievesCustomerById() {
		CustomerResponse created = customerService.createCustomer(newCustomerRequest());

		assertNotNull(created.id());
		assertEquals(CustomerStatus.ACTIVE, created.status());
		assertNotNull(created.createdAt());
		assertNotNull(created.updatedAt());
		assertEquals(created, customerService.getCustomer(created.id()));
		assertEquals(1, jdbcTemplate.queryForObject(
				"""
				SELECT COUNT(*) FROM audit_logs
				WHERE event_type = 'CUSTOMER_CREATED' AND entity_id = ?
				""",
				Integer.class,
				created.id()));
	}

	@Test
	void retrievesCustomerListWithPagination() {
		CustomerResponse created = customerService.createCustomer(newCustomerRequest());

		Page<CustomerResponse> customers = customerService.getCustomers(0, 20);

		assertTrue(customers.getContent().stream()
				.anyMatch(customer -> customer.id().equals(created.id())));
	}

	@Test
	void updatesCustomerDetailsAndTimestamp() throws InterruptedException {
		CustomerResponse created = customerService.createCustomer(newCustomerRequest());
		Thread.sleep(5);

		CustomerResponse updated = customerService.updateCustomer(created.id(),
				new UpdateCustomerRequest(
						"Augusta", "King", created.email(), created.phoneNumber(),
						created.dateOfBirth(), created.addressLine1(), created.addressLine2(),
						created.city(), created.stateRegion(), created.postalCode(),
						created.countryCode()));

		assertEquals("Augusta", updated.firstName());
		assertEquals(created.id(), updated.id());
		assertEquals(created.createdAt(), updated.createdAt());
		assertTrue(updated.updatedAt().isAfter(created.updatedAt()));
	}

	@Test
	void updatesCustomerStatus() {
		CustomerResponse created = customerService.createCustomer(newCustomerRequest());

		CustomerResponse updated = customerService.updateCustomerStatus(
				created.id(), CustomerStatus.SUSPENDED);

		assertEquals(CustomerStatus.SUSPENDED, updated.status());
	}

	@Test
	void normalizesPhoneNumberBeforeSaving() {
		CreateCustomerRequest request = newCustomerRequest();
		CreateCustomerRequest requestWithFormattedPhone = new CreateCustomerRequest(
				request.firstName(), request.lastName(), request.email(), "+1 (415) 555-2671",
				request.dateOfBirth(), request.addressLine1(), request.addressLine2(),
				request.city(), request.stateRegion(), request.postalCode(), request.countryCode());

		CustomerResponse created = customerService.createCustomer(requestWithFormattedPhone);

		assertEquals("+14155552671", created.phoneNumber());
	}

	@Test
	void reportsCustomerNotFound() {
		UUID missingId = UUID.randomUUID();

		assertThrows(CustomerNotFoundException.class,
				() -> customerService.getCustomer(missingId));
	}

	@Test
	void rejectsDuplicateEmailWithoutCaseSensitivity() {
		CreateCustomerRequest request = newCustomerRequest();
		customerService.createCustomer(request);

		CreateCustomerRequest duplicateWithDifferentCase = new CreateCustomerRequest(
				request.firstName(), request.lastName(), request.email().toUpperCase(Locale.ROOT),
				request.phoneNumber(), request.dateOfBirth(), request.addressLine1(),
				request.addressLine2(), request.city(), request.stateRegion(),
				request.postalCode(), request.countryCode());

		assertThrows(DuplicateCustomerEmailException.class,
				() -> customerService.createCustomer(duplicateWithDifferentCase));
	}

	private CreateCustomerRequest newCustomerRequest() {
		String suffix = UUID.randomUUID().toString();
		return new CreateCustomerRequest(
				"Ada", "Lovelace", "ada-" + suffix + "@example.test", "+14155552671",
				LocalDate.of(1990, 12, 10), "1 Analytical Engine Way", null,
				"London", null, "N1", "GB");
	}
}
