package banking_transaction_management_system.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import banking_transaction_management_system.dto.ReverseTransactionRequest;
import banking_transaction_management_system.dto.TransactionRequest;
import banking_transaction_management_system.dto.TransactionResponse;
import banking_transaction_management_system.dto.TransferRequest;
import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.entity.TransactionType;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.security.ActiveUserJwtAuthenticationConverter;
import banking_transaction_management_system.security.JwtConfiguration;
import banking_transaction_management_system.security.SecurityConfiguration;
import banking_transaction_management_system.service.AuditService;
import banking_transaction_management_system.service.TransactionService;

@WebMvcTest(TransactionController.class)
@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "CUSTOMER")
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import({SecurityConfiguration.class, JwtConfiguration.class,
		ActiveUserJwtAuthenticationConverter.class})
class TransactionControllerTest {

	private static final UUID USER_ID =
			UUID.fromString("aa3f65f3-9377-4e8f-a189-37cf318c96a0");
	private static final UUID ACCOUNT_ID =
			UUID.fromString("bb3f65f3-9377-4e8f-a189-37cf318c96a0");
	private static final UUID TRANSACTION_ID =
			UUID.fromString("cc3f65f3-9377-4e8f-a189-37cf318c96a0");

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private TransactionService transactionService;

	@MockitoBean
	private AppUserRepository appUserRepository;

	@MockitoBean
	private AuditService auditService;

	@Test
	void depositDelegatesAuthenticatedUserAndReturnsCompletedTransaction() throws Exception {
		when(transactionService.deposit(
				USER_ID, new TransactionRequest(
						ACCOUNT_ID, new BigDecimal("5000.00"), "Cash deposit", "deposit-1")))
				.thenReturn(transaction(TransactionType.DEPOSIT, TransactionStatus.SUCCESS));

		mockMvc.perform(post("/api/transactions/deposit")
						.contentType("application/json")
						.content("""
								{
								  "accountId": "%s",
								  "amount": 5000.00,
								  "description": "Cash deposit",
								  "idempotencyKey": "deposit-1"
								}
								""".formatted(ACCOUNT_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(TRANSACTION_ID.toString()))
				.andExpect(jsonPath("$.type").value("DEPOSIT"))
				.andExpect(jsonPath("$.status").value("SUCCESS"));

		verify(transactionService).deposit(
				USER_ID, new TransactionRequest(
						ACCOUNT_ID, new BigDecimal("5000.00"), "Cash deposit", "deposit-1"));
	}

	@Test
	void withdrawalDelegatesToService() throws Exception {
		when(transactionService.withdraw(
				USER_ID, new TransactionRequest(
						ACCOUNT_ID, new BigDecimal("1000.00"), "ATM withdrawal", "withdraw-1")))
				.thenReturn(transaction(TransactionType.WITHDRAWAL, TransactionStatus.SUCCESS));

		mockMvc.perform(post("/api/transactions/withdrawal")
						.contentType("application/json")
						.content("""
								{
								  "accountId": "%s",
								  "amount": 1000.00,
								  "description": "ATM withdrawal",
								  "idempotencyKey": "withdraw-1"
								}
								""".formatted(ACCOUNT_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.type").value("WITHDRAWAL"));

		verify(transactionService).withdraw(
				USER_ID, new TransactionRequest(
						ACCOUNT_ID, new BigDecimal("1000.00"), "ATM withdrawal", "withdraw-1"));
	}

	@Test
	void transferDelegatesAuthenticatedUserAndReturnsTransactionDetails() throws Exception {
		UUID destinationAccountId =
				UUID.fromString("dd3f65f3-9377-4e8f-a189-37cf318c96a0");
		when(transactionService.transfer(
				USER_ID,
				new TransferRequest(
						ACCOUNT_ID,
						destinationAccountId,
						new BigDecimal("250.00"),
						"Transfer between accounts",
						"transfer-1")))
				.thenReturn(new TransactionResponse(
						TRANSACTION_ID,
						456L,
						TransactionType.TRANSFER,
						TransactionStatus.SUCCESS,
						new BigDecimal("250.00"),
						"INR",
						ACCOUNT_ID,
						destinationAccountId,
						"Transfer between accounts",
						"transfer-1",
						null,
						null,
						OffsetDateTime.now(ZoneOffset.UTC),
						OffsetDateTime.now(ZoneOffset.UTC)));

		mockMvc.perform(post("/api/transactions/transfer")
						.contentType("application/json")
						.content("""
								{
								  "sourceAccountId": "%s",
								  "destinationAccountId": "%s",
								  "amount": 250.00,
								  "description": "Transfer between accounts",
								  "idempotencyKey": "transfer-1"
								}
								""".formatted(ACCOUNT_ID, destinationAccountId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(TRANSACTION_ID.toString()))
				.andExpect(jsonPath("$.sourceAccountId").value(ACCOUNT_ID.toString()))
				.andExpect(jsonPath("$.destinationAccountId").value(destinationAccountId.toString()))
				.andExpect(jsonPath("$.type").value("TRANSFER"))
				.andExpect(jsonPath("$.status").value("SUCCESS"))
				.andExpect(jsonPath("$.amount").value(250.00))
				.andExpect(jsonPath("$.currency").value("INR"))
				.andExpect(jsonPath("$.description").value("Transfer between accounts"))
				.andExpect(jsonPath("$.createdAt").isNotEmpty());

		verify(transactionService).transfer(
				USER_ID,
				new TransferRequest(
						ACCOUNT_ID,
						destinationAccountId,
						new BigDecimal("250.00"),
						"Transfer between accounts",
						"transfer-1"));
	}

	@Test
	void reversalDelegatesAuthenticatedUserAndReturnsTransactionDetails() throws Exception {
		when(transactionService.reverse(
				USER_ID,
				TRANSACTION_ID,
				new ReverseTransactionRequest("Incorrect transaction", "reverse-1")))
				.thenReturn(new TransactionResponse(
						TRANSACTION_ID,
						789L,
						TransactionType.REVERSAL,
						TransactionStatus.SUCCESS,
						new BigDecimal("100.00"),
						"INR",
						ACCOUNT_ID,
						UUID.randomUUID(),
						"Incorrect transaction",
						"reverse-1",
						null,
						null,
						OffsetDateTime.now(ZoneOffset.UTC),
						OffsetDateTime.now(ZoneOffset.UTC)));

		mockMvc.perform(post("/api/transactions/{transactionId}/reverse", TRANSACTION_ID)
						.contentType("application/json")
						.content("""
								{
								  "description": "Incorrect transaction",
								  "idempotencyKey": "reverse-1"
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(TRANSACTION_ID.toString()))
				.andExpect(jsonPath("$.type").value("REVERSAL"))
				.andExpect(jsonPath("$.status").value("SUCCESS"))
				.andExpect(jsonPath("$.amount").value(100.00))
				.andExpect(jsonPath("$.description").value("Incorrect transaction"));

		verify(transactionService).reverse(
				USER_ID,
				TRANSACTION_ID,
				new ReverseTransactionRequest("Incorrect transaction", "reverse-1"));
	}

	@Test
	void rejectedBusinessRequestReturnsUnprocessableEntity() throws Exception {
		when(transactionService.withdraw(
				USER_ID, new TransactionRequest(
						ACCOUNT_ID, new BigDecimal("5000.00"), null, "withdraw-2")))
				.thenReturn(transaction(TransactionType.WITHDRAWAL, TransactionStatus.REJECTED));

		mockMvc.perform(post("/api/transactions/withdrawal")
						.contentType("application/json")
						.content("""
								{
								  "accountId": "%s",
								  "amount": 5000.00,
								  "idempotencyKey": "withdraw-2"
								}
								""".formatted(ACCOUNT_ID)))
				.andExpect(status().is(422))
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.failureCode").value("INSUFFICIENT_FUNDS"));
	}

	@Test
	void zeroNegativeAndOverPrecisionAmountsAreRejectedByValidation() throws Exception {
		for (String amount : new String[] {"0.00", "-1.00", "1.001"}) {
			mockMvc.perform(post("/api/transactions/deposit")
							.contentType("application/json")
							.content("""
									{
									  "accountId": "%s",
									  "amount": %s,
									  "idempotencyKey": "invalid-%s"
									}
									""".formatted(ACCOUNT_ID, amount, amount)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value("Request validation failed."));
		}

		verifyNoInteractions(transactionService);
	}

	@Test
	void transferRejectsZeroNegativeAndOverPrecisionAmounts() throws Exception {
		UUID destinationAccountId =
				UUID.fromString("dd3f65f3-9377-4e8f-a189-37cf318c96a0");
		for (String amount : new String[] {"0.00", "-1.00", "1.001"}) {
			mockMvc.perform(post("/api/transactions/transfer")
							.contentType("application/json")
							.content("""
									{
									  "sourceAccountId": "%s",
									  "destinationAccountId": "%s",
									  "amount": %s,
									  "idempotencyKey": "invalid-transfer-%s"
									}
									""".formatted(ACCOUNT_ID, destinationAccountId,
									amount, amount)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value("Request validation failed."));
		}

		verifyNoInteractions(transactionService);
	}

	@Test
	@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "ADMIN")
	void adminCannotInitiateCustomerTransactions() throws Exception {
		mockMvc.perform(post("/api/transactions/deposit")
						.contentType("application/json")
						.content("""
								{
								  "accountId": "%s",
								  "amount": 10.00,
								  "idempotencyKey": "admin-attempt"
								}
								""".formatted(ACCOUNT_ID)))
				.andExpect(status().isForbidden());

		verifyNoInteractions(transactionService);
	}

	@Test
	@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "ADMIN")
	void adminCannotInitiateTransfers() throws Exception {
		mockMvc.perform(post("/api/transactions/transfer")
						.contentType("application/json")
						.content("""
								{
								  "sourceAccountId": "%s",
								  "destinationAccountId": "%s",
								  "amount": 10.00,
								  "idempotencyKey": "admin-transfer"
								}
								""".formatted(ACCOUNT_ID, TRANSACTION_ID)))
				.andExpect(status().isForbidden());

		verifyNoInteractions(transactionService);
	}

	@Test
	@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "ADMIN")
	void adminCannotInitiateReversals() throws Exception {
		mockMvc.perform(post("/api/transactions/{transactionId}/reverse", TRANSACTION_ID)
						.contentType("application/json")
						.content("""
								{
								  "idempotencyKey": "admin-reversal"
								}
								"""))
				.andExpect(status().isForbidden());

		verifyNoInteractions(transactionService);
	}

	@Test
	void reversalRequiresAnIdempotencyKey() throws Exception {
		mockMvc.perform(post("/api/transactions/{transactionId}/reverse", TRANSACTION_ID)
						.contentType("application/json")
						.content("""
								{
								  "description": "Missing key"
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("Request validation failed."));

		verifyNoInteractions(transactionService);
	}

	private TransactionResponse transaction(
			TransactionType type,
			TransactionStatus status) {
		return new TransactionResponse(
				TRANSACTION_ID,
				123L,
				type,
				status,
				new BigDecimal("100.00"),
				"INR",
				UUID.randomUUID(),
				ACCOUNT_ID,
				null,
				"transaction-key",
				status == TransactionStatus.REJECTED ? "INSUFFICIENT_FUNDS" : null,
				status == TransactionStatus.REJECTED ? "Insufficient balance." : null,
				OffsetDateTime.now(ZoneOffset.UTC),
				OffsetDateTime.now(ZoneOffset.UTC));
	}
}
