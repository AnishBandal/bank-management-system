package banking_transaction_management_system.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import banking_transaction_management_system.dto.AuditLogPageResponse;
import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.security.ActiveUserJwtAuthenticationConverter;
import banking_transaction_management_system.security.JwtConfiguration;
import banking_transaction_management_system.security.SecurityConfiguration;
import banking_transaction_management_system.service.AuditService;

@WebMvcTest(AuditLogController.class)
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import({SecurityConfiguration.class, JwtConfiguration.class,
		ActiveUserJwtAuthenticationConverter.class})
class AuditLogControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AuditService auditService;

	@MockitoBean
	private AppUserRepository appUserRepository;

	@Test
	@WithMockUser(username = "aa3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "ADMIN")
	void adminCanFilterAndPageAuditLogs() throws Exception {
		UUID actorUserId = UUID.fromString("aa3f65f3-9377-4e8f-a189-37cf318c96a0");
		when(auditService.getAuditLogs(
				"TRANSFER_SUCCESS",
				AuditEntityType.TRANSACTION,
				actorUserId,
				LocalDate.of(2026, 1, 1),
				LocalDate.of(2026, 1, 31),
				1,
				10))
				.thenReturn(new AuditLogPageResponse(List.of(), 1, 10, 0, 0));

		mockMvc.perform(get("/api/admin/audit-logs")
						.param("eventType", "TRANSFER_SUCCESS")
						.param("entityType", "TRANSACTION")
						.param("actorUserId", actorUserId.toString())
						.param("fromDate", "2026-01-01")
						.param("toDate", "2026-01-31")
						.param("page", "1")
						.param("size", "10"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(1))
				.andExpect(jsonPath("$.size").value(10))
				.andExpect(jsonPath("$.content").isEmpty());

		verify(auditService).getAuditLogs(
				"TRANSFER_SUCCESS",
				AuditEntityType.TRANSACTION,
				actorUserId,
				LocalDate.of(2026, 1, 1),
				LocalDate.of(2026, 1, 31),
				1,
				10);
	}

	@Test
	@WithMockUser(roles = "CUSTOMER")
	void customerCannotAccessAuditLogs() throws Exception {
		mockMvc.perform(get("/api/admin/audit-logs"))
				.andExpect(status().isForbidden());

		verify(auditService).recordSecurityAccessAttempt(any(), eq(true), eq("GET"));
	}
}
