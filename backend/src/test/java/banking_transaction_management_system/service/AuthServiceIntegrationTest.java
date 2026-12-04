package banking_transaction_management_system.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import banking_transaction_management_system.dto.AuthenticatedUserResponse;
import banking_transaction_management_system.dto.CreateCustomerRequest;
import banking_transaction_management_system.dto.CustomerResponse;
import banking_transaction_management_system.dto.LoginRequest;
import banking_transaction_management_system.dto.RegisterRequest;
import banking_transaction_management_system.dto.TokenResponse;
import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.entity.CustomerStatus;
import banking_transaction_management_system.entity.Role;
import banking_transaction_management_system.exception.AuthenticationFailedException;
import banking_transaction_management_system.exception.CustomerAlreadyRegisteredException;
import banking_transaction_management_system.exception.CustomerNotEligibleException;
import banking_transaction_management_system.exception.CustomerNotFoundException;
import banking_transaction_management_system.exception.UsernameAlreadyExistsException;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.repository.RefreshTokenRepository;
import banking_transaction_management_system.repository.RoleRepository;
import banking_transaction_management_system.security.ActiveUserJwtAuthenticationConverter;
import banking_transaction_management_system.security.JwtTokenService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@EnabledIfEnvironmentVariable(named = "BTMS_DB_URL", matches = "jdbc:postgresql:.+")
class AuthServiceIntegrationTest {

	private static final String PASSWORD = "correct horse battery staple";

	@Autowired
	private AuthService authService;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private CustomerService customerService;

	@Autowired
	private AppUserRepository appUserRepository;

	@Autowired
	private RefreshTokenRepository refreshTokenRepository;

	@Autowired
	private RoleRepository roleRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private JwtDecoder jwtDecoder;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@PersistenceContext
	private EntityManager entityManager;

	@Autowired
	private ActiveUserJwtAuthenticationConverter activeUserJwtAuthenticationConverter;

	@Test
	void registersExistingCustomerWithHashedPasswordAndCustomerRole() {
		RegisterRequest request = newRegisterRequest();

		AuthenticatedUserResponse response = authService.register(request);
		AppUser user = appUserRepository.findByUsernameForUpdate(request.username()).orElseThrow();

		assertNotNull(response.id());
		assertEquals(request.customerId(), response.customerId());
		assertEquals("CUSTOMER", response.roles().iterator().next());
		assertNotEquals(request.password(), user.getPasswordHash());
		assertTrue(passwordEncoder.matches(request.password(), user.getPasswordHash()));
	}

	@Test
	void rejectsDuplicateUsernameIgnoringCase() {
		RegisterRequest request = newRegisterRequest();
		authService.register(request);

		RegisterRequest duplicateUsername = new RegisterRequest(
				createCustomer().id(), request.username().toUpperCase(), PASSWORD);

		assertThrows(UsernameAlreadyExistsException.class,
				() -> authService.register(duplicateUsername));
	}

	@Test
	void rejectsCustomerAlreadyLinkedToAnotherUser() {
		RegisterRequest request = newRegisterRequest();
		authService.register(request);

		assertThrows(CustomerAlreadyRegisteredException.class,
				() -> authService.register(new RegisterRequest(
						request.customerId(), "second-" + UUID.randomUUID(), PASSWORD)));
	}

	@Test
	void rejectsRegistrationForUnknownCustomer() {
		assertThrows(CustomerNotFoundException.class,
				() -> authService.register(new RegisterRequest(
						UUID.randomUUID(), "user-" + UUID.randomUUID(), PASSWORD)));
	}

	@Test
	void rejectsRegistrationForSuspendedCustomer() {
		CustomerResponse customer = createCustomer();
		customerService.updateCustomerStatus(customer.id(), CustomerStatus.SUSPENDED);

		assertThrows(CustomerNotEligibleException.class,
				() -> authService.register(new RegisterRequest(
						customer.id(), "user-" + UUID.randomUUID(), PASSWORD)));
	}

	@Test
	void loginReturnsSignedJwtWithUserAndRoleClaims() {
		RegisterRequest request = newRegisterRequest();
		AuthenticatedUserResponse user = authService.register(request);

		TokenResponse tokens = authService.login(
				new LoginRequest(request.username(), request.password()));
		Jwt decoded = jwtDecoder.decode(tokens.accessToken());
		AppUser authenticatedUser = appUserRepository
				.findByUsernameForUpdate(request.username()).orElseThrow();

		assertEquals(user.id().toString(), decoded.getSubject());
		assertEquals(List.of("CUSTOMER"), decoded.getClaimAsStringList("roles"));
		assertEquals("Bearer", tokens.tokenType());
		assertNotNull(tokens.refreshToken());
		assertNotNull(authenticatedUser.getLastLoginAt());
		assertEquals(1, jdbcTemplate.queryForObject(
				"""
				SELECT COUNT(*) FROM audit_logs
				WHERE event_type = 'LOGIN_SUCCESS' AND actor_user_id = ?
				  AND entity_id = ?
				""",
				Integer.class,
				user.id(),
				user.id()));

		assertTrue(activeUserJwtAuthenticationConverter.convert(decoded).getAuthorities()
				.stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_CUSTOMER")));
		assertThrows(JwtException.class,
				() -> jwtDecoder.decode(tokens.accessToken() + "tampered"));
	}

	@Test
	void signedAccessTokenAuthenticatesCurrentUserEndpoint() throws Exception {
		RegisterRequest request = newRegisterRequest();
		AuthenticatedUserResponse user = authService.register(request);
		TokenResponse tokens = authService.login(
				new LoginRequest(request.username(), request.password()));

		mockMvc.perform(get("/api/auth/me")
						.header("Authorization", "Bearer " + tokens.accessToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(user.id().toString()))
				.andExpect(jsonPath("$.username").value(request.username()));
	}

	@Test
	void customerJwtCannotAccessCustomerAdministration() throws Exception {
		RegisterRequest request = newRegisterRequest();
		authService.register(request);
		TokenResponse tokens = authService.login(
				new LoginRequest(request.username(), request.password()));

		mockMvc.perform(get("/api/customers")
						.header("Authorization", "Bearer " + tokens.accessToken()))
				.andExpect(status().isForbidden());
	}

	@Test
	void adminJwtCanAccessCustomerAdministration() throws Exception {
		String username = "admin-" + UUID.randomUUID();
		Role adminRole = roleRepository.findById("ADMIN").orElseThrow();
		AppUser adminUser = new AppUser(
				null, username, passwordEncoder.encode(PASSWORD), adminRole);
		appUserRepository.saveAndFlush(adminUser);
		TokenResponse tokens = authService.login(new LoginRequest(username, PASSWORD));

		mockMvc.perform(get("/api/customers")
						.header("Authorization", "Bearer " + tokens.accessToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isArray());
	}

	@Test
	void invalidCredentialsAreGenericAndPersistFailedAttempt() {
		RegisterRequest request = newRegisterRequest();
		authService.register(request);

		AuthenticationFailedException wrongPassword = assertThrows(
				AuthenticationFailedException.class,
				() -> authService.login(new LoginRequest(request.username(), "wrong password")));
		AuthenticationFailedException unknownUsername = assertThrows(
				AuthenticationFailedException.class,
				() -> authService.login(new LoginRequest("unknown-" + UUID.randomUUID(), PASSWORD)));

		assertEquals(wrongPassword.getMessage(), unknownUsername.getMessage());
		assertEquals(1, appUserRepository.findByUsernameForUpdate(request.username())
				.orElseThrow().getFailedLoginAttempts());
		assertEquals(2, jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM audit_logs WHERE event_type = 'LOGIN_FAILURE'",
				Integer.class));
	}

	@Test
	void disabledUserCannotLogin() {
		RegisterRequest request = newRegisterRequest();
		authService.register(request);
		AppUser user = appUserRepository.findByUsernameForUpdate(request.username()).orElseThrow();
		user.disable();
		appUserRepository.saveAndFlush(user);

		assertThrows(AuthenticationFailedException.class,
				() -> authService.login(new LoginRequest(request.username(), PASSWORD)));
	}

	@Test
	void disabledUserCannotUsePreviouslyIssuedAccessToken() {
		RegisterRequest request = newRegisterRequest();
		authService.register(request);
		TokenResponse tokens = authService.login(
				new LoginRequest(request.username(), request.password()));
		AppUser user = appUserRepository.findByUsernameForUpdate(request.username()).orElseThrow();
		user.disable();
		appUserRepository.saveAndFlush(user);
		Jwt decoded = jwtDecoder.decode(tokens.accessToken());

		assertThrows(BadCredentialsException.class,
				() -> activeUserJwtAuthenticationConverter.convert(decoded));
	}

	@Test
	void locksUserAfterFiveFailedLogins() {
		RegisterRequest request = newRegisterRequest();
		authService.register(request);

		for (int attempt = 0; attempt < 5; attempt++) {
			assertThrows(AuthenticationFailedException.class,
					() -> authService.login(new LoginRequest(request.username(), "wrong password")));
		}

		AppUser lockedUser = appUserRepository.findByUsernameForUpdate(request.username())
				.orElseThrow();
		assertEquals(5, lockedUser.getFailedLoginAttempts());
		assertTrue(lockedUser.getLockedUntil().isAfter(OffsetDateTime.now(ZoneOffset.UTC)));
		assertEquals(1, jdbcTemplate.queryForObject(
				"""
				SELECT COUNT(*) FROM audit_logs
				WHERE event_type = 'ACCOUNT_LOCKED' AND entity_id = ?
				""",
				Integer.class,
				lockedUser.getId()));
		assertThrows(AuthenticationFailedException.class,
				() -> authService.login(new LoginRequest(request.username(), request.password())));
	}

	@Test
	void rotatesRefreshTokenAndRejectsReuse() {
		RegisterRequest request = newRegisterRequest();
		authService.register(request);
		TokenResponse initial = authService.login(
				new LoginRequest(request.username(), request.password()));
		String oldHash = jwtTokenService.hashRefreshToken(initial.refreshToken());

		TokenResponse rotated = authService.refresh(initial.refreshToken());

		assertNotEquals(initial.refreshToken(), rotated.refreshToken());
		var storedOldToken = refreshTokenRepository.findByTokenHashForUpdate(oldHash).orElseThrow();
		assertEquals(oldHash, storedOldToken.getTokenHash());
		assertNotEquals(initial.refreshToken(), storedOldToken.getTokenHash());
		assertNotNull(storedOldToken.getRevokedAt());
		assertEquals(1, jdbcTemplate.queryForObject(
				"""
				SELECT COUNT(*) FROM audit_logs
				WHERE event_type = 'REFRESH_TOKEN_ROTATED' AND actor_user_id = ?
				""",
				Integer.class,
				appUserRepository.findByUsernameForUpdate(request.username()).orElseThrow().getId()));
		assertThrows(AuthenticationFailedException.class,
				() -> authService.refresh(initial.refreshToken()));
	}

	@Test
	void rejectsExpiredRefreshToken() {
		RegisterRequest request = newRegisterRequest();
		authService.register(request);
		TokenResponse tokens = authService.login(
				new LoginRequest(request.username(), request.password()));
		String tokenHash = jwtTokenService.hashRefreshToken(tokens.refreshToken());

		jdbcTemplate.update(
				"""
				UPDATE refresh_tokens
				SET issued_at = now() - interval '2 minutes',
				    expires_at = now() - interval '1 minute'
				WHERE token_hash = ?
				""",
				tokenHash);
		entityManager.clear();

		assertThrows(AuthenticationFailedException.class,
				() -> authService.refresh(tokens.refreshToken()));
	}

	@Test
	void logoutRevokesRefreshToken() {
		RegisterRequest request = newRegisterRequest();
		AuthenticatedUserResponse user = authService.register(request);
		TokenResponse tokens = authService.login(
				new LoginRequest(request.username(), request.password()));

		authService.logout(user.id(), tokens.refreshToken());

		assertEquals(1, jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM audit_logs WHERE event_type = 'LOGOUT_SUCCESS' AND actor_user_id = ?",
				Integer.class,
				user.id()));
		assertThrows(AuthenticationFailedException.class,
				() -> authService.refresh(tokens.refreshToken()));
	}

	@Test
	void rejectsExpiredJwt() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		JwtClaimsSet expiredClaims = JwtClaimsSet.builder()
				.issuer("btms")
				.subject(UUID.randomUUID().toString())
				.issuedAt(now.minusMinutes(10).toInstant())
				.expiresAt(now.minusMinutes(5).toInstant())
				.claim("roles", List.of("CUSTOMER"))
				.build();
		String expiredToken = jwtEncoder.encode(JwtEncoderParameters.from(
				JwsHeader.with(MacAlgorithm.HS256).type("JWT").build(),
				expiredClaims)).getTokenValue();

		assertThrows(JwtException.class, () -> jwtDecoder.decode(expiredToken));
	}

	private RegisterRequest newRegisterRequest() {
		UUID customerId = createCustomer().id();
		return new RegisterRequest(customerId, "user-" + UUID.randomUUID(), PASSWORD);
	}

	private CustomerResponse createCustomer() {
		return customerService.createCustomer(new CreateCustomerRequest(
				"Ada", "Lovelace", "auth-" + UUID.randomUUID() + "@example.test",
				"+14155552671", LocalDate.of(1990, 12, 10), null, null,
				"London", null, "N1", "GB"));
	}
}
