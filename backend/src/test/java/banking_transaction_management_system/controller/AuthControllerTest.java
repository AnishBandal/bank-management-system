package banking_transaction_management_system.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import banking_transaction_management_system.dto.AuthenticatedUserResponse;
import banking_transaction_management_system.dto.LoginRequest;
import banking_transaction_management_system.dto.RegisterRequest;
import banking_transaction_management_system.dto.TokenResponse;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.security.ActiveUserJwtAuthenticationConverter;
import banking_transaction_management_system.security.JwtConfiguration;
import banking_transaction_management_system.security.SecurityConfiguration;
import banking_transaction_management_system.service.AuditService;
import banking_transaction_management_system.service.AuthService;

@WebMvcTest(AuthController.class)
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import({SecurityConfiguration.class, JwtConfiguration.class,
		ActiveUserJwtAuthenticationConverter.class})
class AuthControllerTest {

	private static final UUID USER_ID = UUID.fromString("6fda67be-47ae-4a14-8cf5-c851679e61c1");
	private static final UUID CUSTOMER_ID = UUID.fromString("a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a11");
	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AuthService authService;

	@MockitoBean
	private AppUserRepository appUserRepository;

	@MockitoBean
	private AuditService auditService;

	@Test
	void registerReturnsSafeUserResponse() throws Exception {
		when(authService.register(any(RegisterRequest.class))).thenReturn(
				new AuthenticatedUserResponse(USER_ID, CUSTOMER_ID, "ada", Set.of("CUSTOMER")));

		mockMvc.perform(post("/api/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerId": "a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a11",
								  "username": "ada",
								  "password": "correct horse battery staple"
								}
								"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(USER_ID.toString()))
				.andExpect(jsonPath("$.roles[0]").value("CUSTOMER"))
				.andExpect(jsonPath("$.passwordHash").doesNotExist())
				.andExpect(jsonPath("$.refreshToken").doesNotExist());
	}

	@Test
	void loginReturnsTokenPair() throws Exception {
		when(authService.login(any(LoginRequest.class))).thenReturn(
				new TokenResponse("signed-access-token", "opaque-refresh-token", "Bearer", 900));

		mockMvc.perform(post("/api/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"username":"ada","password":"correct horse battery staple"}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accessToken").value("signed-access-token"))
				.andExpect(jsonPath("$.refreshToken").value("opaque-refresh-token"))
				.andExpect(jsonPath("$.tokenType").value("Bearer"))
				.andExpect(jsonPath("$.expiresIn").value(900));
	}

	@Test
	void refreshDelegatesPresentedToken() throws Exception {
		when(authService.refresh("old-refresh-token")).thenReturn(
				new TokenResponse("new-access-token", "new-refresh-token", "Bearer", 900));

		mockMvc.perform(post("/api/auth/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"refreshToken\":\"old-refresh-token\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.refreshToken").value("new-refresh-token"));

		verify(authService).refresh("old-refresh-token");
	}

	@Test
	void currentUserRequiresAndUsesJwtIdentity() throws Exception {
		when(authService.getCurrentUser(USER_ID)).thenReturn(
				new AuthenticatedUserResponse(USER_ID, CUSTOMER_ID, "ada", Set.of("CUSTOMER")));

		mockMvc.perform(get("/api/auth/me")
						.with(jwt().jwt(token -> token.subject(USER_ID.toString()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.username").value("ada"));

		verify(authService).getCurrentUser(USER_ID);
	}

	@Test
	void logoutRequiresAuthenticatedUserAndRevokesPresentedToken() throws Exception {
		mockMvc.perform(post("/api/auth/logout")
						.with(jwt().jwt(token -> token.subject(USER_ID.toString())))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"refreshToken\":\"current-refresh-token\"}"))
				.andExpect(status().isNoContent());

		verify(authService).logout(USER_ID, "current-refresh-token");
	}

	@Test
	void invalidRegistrationRequestIsRejectedBeforeServiceCall() throws Exception {
		mockMvc.perform(post("/api/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"customerId":"not-a-uuid","username":"ab","password":"short"}
								"""))
				.andExpect(status().isBadRequest());
	}
}
