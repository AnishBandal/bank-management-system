package banking_transaction_management_system.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import banking_transaction_management_system.dto.AccountResponse;
import banking_transaction_management_system.dto.CreateAccountRequest;
import banking_transaction_management_system.entity.AccountStatus;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.security.ActiveUserJwtAuthenticationConverter;
import banking_transaction_management_system.security.JwtConfiguration;
import banking_transaction_management_system.security.SecurityConfiguration;
import banking_transaction_management_system.service.AuditService;
import banking_transaction_management_system.service.AccountService;

@WebMvcTest(AccountController.class)
@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "ADMIN")
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import({SecurityConfiguration.class, JwtConfiguration.class,
		ActiveUserJwtAuthenticationConverter.class})
class AccountControllerTest {

	private static final UUID USER_ID =
			UUID.fromString("aa3f65f3-9377-4e8f-a189-37cf318c96a0");
	private static final UUID CUSTOMER_ID =
			UUID.fromString("bb3f65f3-9377-4e8f-a189-37cf318c96a0");
	private static final UUID ACCOUNT_ID =
			UUID.fromString("cc3f65f3-9377-4e8f-a189-37cf318c96a0");

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AccountService accountService;

	@MockitoBean
	private AppUserRepository appUserRepository;

	@MockitoBean
	private AuditService auditService;

	@Test
	void createAccountReturnsCreatedResponseAndLocation() throws Exception {
		when(accountService.createAccount(eq(USER_ID), any(CreateAccountRequest.class)))
				.thenReturn(accountResponse(AccountStatus.ACTIVE));

		mockMvc.perform(post("/api/accounts")
						.contentType("application/json")
						.content("""
								{
								  "customerId": "%s",
								  "accountType": "SAVINGS",
								  "currency": "INR"
								}
								""".formatted(CUSTOMER_ID)))
				.andExpect(status().isCreated())
				.andExpect(header().string("Location", "/api/accounts/" + ACCOUNT_ID))
				.andExpect(jsonPath("$.accountType").value("SAVINGS"))
				.andExpect(jsonPath("$.balance").value(0))
				.andExpect(jsonPath("$.status").value("ACTIVE"));

		verify(accountService).createAccount(eq(USER_ID), any(CreateAccountRequest.class));
	}

	@Test
	void rejectsSystemAccountTypeBeforeCallingService() throws Exception {
		mockMvc.perform(post("/api/accounts")
						.contentType("application/json")
						.content("""
								{
								  "customerId": "%s",
								  "accountType": "SYSTEM",
								  "currency": "INR"
								}
								""".formatted(CUSTOMER_ID)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("Request validation failed."));

		verifyNoInteractions(accountService);
	}

	@Test
	void databaseConstraintErrorsDoNotExposeInternalDetails() throws Exception {
		when(accountService.createAccount(eq(USER_ID), any(CreateAccountRequest.class)))
				.thenThrow(new DataIntegrityViolationException("private SQL constraint detail"));

		mockMvc.perform(post("/api/accounts")
						.contentType("application/json")
						.content("""
								{
								  "customerId": "%s",
								  "accountType": "SAVINGS",
								  "currency": "INR"
								}
								""".formatted(CUSTOMER_ID)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message")
						.value("The request conflicts with existing data."))
				.andExpect(content().string(not(containsString("private SQL"))));
	}

	@Test
	void listAccountsReturnsPagedResultsAndPassesFilters() throws Exception {
		Page<AccountResponse> result = new PageImpl<>(
				List.of(accountResponse(AccountStatus.ACTIVE)), PageRequest.of(0, 10), 1);
		when(accountService.getAccounts(
				USER_ID, CUSTOMER_ID, AccountType.SAVINGS, AccountStatus.ACTIVE, 0, 10))
				.thenReturn(result);

		mockMvc.perform(get("/api/accounts")
						.param("customerId", CUSTOMER_ID.toString())
						.param("accountType", "SAVINGS")
						.param("status", "ACTIVE")
						.param("size", "10"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].id").value(ACCOUNT_ID.toString()))
				.andExpect(jsonPath("$.totalElements").value(1));

		verify(accountService).getAccounts(
				USER_ID, CUSTOMER_ID, AccountType.SAVINGS, AccountStatus.ACTIVE, 0, 10);
	}

	@Test
	@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "CUSTOMER")
	void customerAccountRoutePassesAuthenticatedUserAndRequestedCustomer() throws Exception {
		when(accountService.getCustomerAccounts(
				USER_ID, CUSTOMER_ID, null, null, 0, 20))
				.thenReturn(new PageImpl<>(List.of(accountResponse(AccountStatus.ACTIVE))));

		mockMvc.perform(get("/api/customers/{customerId}/accounts", CUSTOMER_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].customerId").value(CUSTOMER_ID.toString()));

		verify(accountService).getCustomerAccounts(
				USER_ID, CUSTOMER_ID, null, null, 0, 20);
	}

	@Test
	void accountDetailsAreReturnedById() throws Exception {
		when(accountService.getAccount(USER_ID, ACCOUNT_ID))
				.thenReturn(accountResponse(AccountStatus.ACTIVE));

		mockMvc.perform(get("/api/accounts/{accountId}", ACCOUNT_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accountNumber").value("1234567890123456"))
				.andExpect(jsonPath("$.balance").value(0));
	}

	@Test
	void adminCanFreezeAccount() throws Exception {
		when(accountService.freezeAccount(USER_ID, ACCOUNT_ID))
				.thenReturn(accountResponse(AccountStatus.FROZEN));

		mockMvc.perform(patch("/api/accounts/{accountId}/freeze", ACCOUNT_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("FROZEN"));

		verify(accountService).freezeAccount(USER_ID, ACCOUNT_ID);
	}

	@Test
	void adminCanActivateAccount() throws Exception {
		when(accountService.activateAccount(USER_ID, ACCOUNT_ID))
				.thenReturn(accountResponse(AccountStatus.ACTIVE));

		mockMvc.perform(patch("/api/accounts/{accountId}/activate", ACCOUNT_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ACTIVE"));

		verify(accountService).activateAccount(USER_ID, ACCOUNT_ID);
	}

	@Test
	void adminCanCloseAccount() throws Exception {
		when(accountService.closeAccount(USER_ID, ACCOUNT_ID))
				.thenReturn(accountResponse(AccountStatus.CLOSED));

		mockMvc.perform(patch("/api/accounts/{accountId}/close", ACCOUNT_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CLOSED"));

		verify(accountService).closeAccount(USER_ID, ACCOUNT_ID);
	}

	@Test
	@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "CUSTOMER")
	void customerCannotPerformAdministrativeAccountActions() throws Exception {
		mockMvc.perform(patch("/api/accounts/{accountId}/freeze", ACCOUNT_ID))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/accounts"))
				.andExpect(status().isForbidden());
		mockMvc.perform(post("/api/accounts")
						.contentType("application/json")
						.content("""
								{
								  "customerId": "%s",
								  "accountType": "SAVINGS",
								  "currency": "INR"
								}
								""".formatted(CUSTOMER_ID)))
				.andExpect(status().isForbidden());

		verifyNoInteractions(accountService);
	}

	private AccountResponse accountResponse(AccountStatus status) {
		OffsetDateTime timestamp = OffsetDateTime.of(
				2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		return new AccountResponse(
				ACCOUNT_ID,
				"1234567890123456",
				CUSTOMER_ID,
				AccountType.SAVINGS,
				"INR",
				status,
				BigDecimal.ZERO,
				LocalDate.of(2026, 1, 1),
				null,
				timestamp,
				timestamp);
	}
}
