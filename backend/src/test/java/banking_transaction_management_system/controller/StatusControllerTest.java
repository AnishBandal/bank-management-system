package banking_transaction_management_system.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import banking_transaction_management_system.dto.StatusResponse;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.security.ActiveUserJwtAuthenticationConverter;
import banking_transaction_management_system.security.JwtConfiguration;
import banking_transaction_management_system.security.SecurityConfiguration;
import banking_transaction_management_system.service.AuditService;
import banking_transaction_management_system.service.StatusService;

@WebMvcTest(StatusController.class)
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import({SecurityConfiguration.class, JwtConfiguration.class,
		ActiveUserJwtAuthenticationConverter.class})
class StatusControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private StatusService statusService;

	@MockitoBean
	private AppUserRepository appUserRepository;

	@MockitoBean
	private AuditService auditService;

	@Test
	void getStatusReturnsServiceResponse() throws Exception {
		StatusResponse response = new StatusResponse(
				"UP",
				"Banking Transaction Management System is running.");
		when(statusService.getStatus()).thenReturn(response);

		mockMvc.perform(get("/api/status"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"))
				.andExpect(jsonPath("$.message")
						.value("Banking Transaction Management System is running."));

		verify(statusService).getStatus();
	}
}
