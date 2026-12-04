package banking_transaction_management_system.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import banking_transaction_management_system.dto.TransactionDetailsResponse;
import banking_transaction_management_system.dto.TransactionHistoryItem;
import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.entity.TransactionType;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.security.ActiveUserJwtAuthenticationConverter;
import banking_transaction_management_system.security.JwtConfiguration;
import banking_transaction_management_system.security.SecurityConfiguration;
import banking_transaction_management_system.service.AuditService;
import banking_transaction_management_system.service.TransactionHistoryService;

@WebMvcTest(TransactionQueryController.class)
@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "CUSTOMER")
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import({SecurityConfiguration.class, JwtConfiguration.class,
		ActiveUserJwtAuthenticationConverter.class})
class TransactionQueryControllerTest {

	private static final UUID USER_ID =
			UUID.fromString("aa3f65f3-9377-4e8f-a189-37cf318c96a0");
	private static final UUID ACCOUNT_ID =
			UUID.fromString("bb3f65f3-9377-4e8f-a189-37cf318c96a0");
	private static final UUID TRANSACTION_ID =
			UUID.fromString("cc3f65f3-9377-4e8f-a189-37cf318c96a0");
	private static final UUID DESTINATION_ACCOUNT_ID =
			UUID.fromString("dd3f65f3-9377-4e8f-a189-37cf318c96a0");

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private TransactionHistoryService transactionHistoryService;

	@MockitoBean
	private AppUserRepository appUserRepository;

	@MockitoBean
	private AuditService auditService;

	@Test
	void accountHistoryDelegatesFiltersAndPagination() throws Exception {
		LocalDate fromDate = LocalDate.of(2026, 12, 1);
		LocalDate toDate = LocalDate.of(2026, 12, 31);
		TransactionHistoryItem item = new TransactionHistoryItem(
				TRANSACTION_ID,
				TransactionType.TRANSFER,
				TransactionStatus.SUCCESS,
				new BigDecimal("25.00"),
				"INR",
				"Monthly transfer",
				OffsetDateTime.of(2026, 12, 4, 10, 0, 0, 0, ZoneOffset.UTC),
				OffsetDateTime.of(2026, 12, 4, 10, 0, 1, 0, ZoneOffset.UTC),
				new BigDecimal("25.00"),
				null);
		when(transactionHistoryService.getAccountHistory(
				USER_ID, ACCOUNT_ID, fromDate, toDate,
				TransactionType.TRANSFER, TransactionStatus.SUCCESS, 1, 10))
				.thenReturn(new PageImpl<>(List.of(item), PageRequest.of(1, 10), 11));

		mockMvc.perform(get("/api/accounts/{accountId}/transactions", ACCOUNT_ID)
						.param("fromDate", "2026-12-01")
						.param("toDate", "2026-12-31")
						.param("type", "TRANSFER")
						.param("status", "SUCCESS")
						.param("page", "1")
						.param("size", "10"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].transactionId")
						.value(TRANSACTION_ID.toString()))
				.andExpect(jsonPath("$.content[0].debit").value(25.00))
				.andExpect(jsonPath("$.content[0].credit").doesNotExist())
				.andExpect(jsonPath("$.page").value(1))
				.andExpect(jsonPath("$.size").value(10))
				.andExpect(jsonPath("$.totalElements").value(11))
				.andExpect(jsonPath("$.totalPages").value(2));

		verify(transactionHistoryService).getAccountHistory(
				USER_ID, ACCOUNT_ID, fromDate, toDate,
				TransactionType.TRANSFER, TransactionStatus.SUCCESS, 1, 10);
	}

	@Test
	void transactionDetailsAreReturnedForAuthorizedCustomers() throws Exception {
		when(transactionHistoryService.getTransactionDetails(USER_ID, TRANSACTION_ID))
				.thenReturn(details());

		mockMvc.perform(get("/api/transactions/{transactionId}", TRANSACTION_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.transactionId").value(TRANSACTION_ID.toString()))
				.andExpect(jsonPath("$.type").value("TRANSFER"))
				.andExpect(jsonPath("$.sourceAccountId").value(ACCOUNT_ID.toString()))
				.andExpect(jsonPath("$.destinationAccountId")
						.value(DESTINATION_ACCOUNT_ID.toString()))
				.andExpect(jsonPath("$.updatedAt").isNotEmpty());

		verify(transactionHistoryService).getTransactionDetails(USER_ID, TRANSACTION_ID);
	}

	@Test
	@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "ADMIN")
	void administratorsCanRequestTransactionDetails() throws Exception {
		when(transactionHistoryService.getTransactionDetails(USER_ID, TRANSACTION_ID))
				.thenReturn(details());

		mockMvc.perform(get("/api/transactions/{transactionId}", TRANSACTION_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.transactionId").value(TRANSACTION_ID.toString()));

		verify(transactionHistoryService).getTransactionDetails(USER_ID, TRANSACTION_ID);
	}

	@Test
	void accountStatementIsReturnedAsDownloadableUtf8Csv() throws Exception {
		when(transactionHistoryService.getAccountStatement(
				USER_ID, ACCOUNT_ID, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
				.thenReturn("Transaction ID,Date and time\r\n".getBytes(StandardCharsets.UTF_8));

		mockMvc.perform(get("/api/accounts/{accountId}/statement", ACCOUNT_ID)
						.param("fromDate", "2026-12-01")
						.param("toDate", "2026-12-31"))
				.andExpect(status().isOk())
				.andExpect(content().contentType("text/csv;charset=UTF-8"))
				.andExpect(header().string(
						"Content-Disposition",
						"attachment; filename=\"account-statement-" + ACCOUNT_ID + ".csv\""))
				.andExpect(content().string("Transaction ID,Date and time\r\n"));

		verify(transactionHistoryService).getAccountStatement(
				USER_ID, ACCOUNT_ID, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));
	}

	private TransactionDetailsResponse details() {
		return new TransactionDetailsResponse(
				TRANSACTION_ID,
				TransactionType.TRANSFER,
				TransactionStatus.SUCCESS,
				new BigDecimal("25.00"),
				"INR",
				ACCOUNT_ID,
				DESTINATION_ACCOUNT_ID,
				"Monthly transfer",
				OffsetDateTime.now(ZoneOffset.UTC),
				OffsetDateTime.now(ZoneOffset.UTC));
	}
}
