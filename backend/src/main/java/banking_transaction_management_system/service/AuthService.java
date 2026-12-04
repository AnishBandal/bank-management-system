package banking_transaction_management_system.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.AuthenticatedUserResponse;
import banking_transaction_management_system.dto.LoginRequest;
import banking_transaction_management_system.dto.RegisterRequest;
import banking_transaction_management_system.dto.TokenResponse;
import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.entity.AuditEventType;
import banking_transaction_management_system.entity.AuditOutcome;
import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.entity.Customer;
import banking_transaction_management_system.entity.CustomerStatus;
import banking_transaction_management_system.entity.RefreshToken;
import banking_transaction_management_system.entity.Role;
import banking_transaction_management_system.exception.AuthenticationFailedException;
import banking_transaction_management_system.exception.CustomerAlreadyRegisteredException;
import banking_transaction_management_system.exception.CustomerNotEligibleException;
import banking_transaction_management_system.exception.CustomerNotFoundException;
import banking_transaction_management_system.exception.InvalidRegistrationRequestException;
import banking_transaction_management_system.exception.UsernameAlreadyExistsException;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.repository.CustomerRepository;
import banking_transaction_management_system.repository.RefreshTokenRepository;
import banking_transaction_management_system.repository.RoleRepository;
import banking_transaction_management_system.security.JwtTokenService;

@Service
public class AuthService {

	private static final int MAX_FAILED_LOGIN_ATTEMPTS = 5;
	private static final long LOCKOUT_MINUTES = 15;
	private static final String USERNAME_INDEX = "uq_app_users_username_lower";
	private static final String CUSTOMER_USER_CONSTRAINT = "uq_app_users_customer";

	private final AppUserRepository appUserRepository;
	private final CustomerRepository customerRepository;
	private final RoleRepository roleRepository;
	private final RefreshTokenRepository refreshTokenRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtTokenService jwtTokenService;
	private final AuditService auditService;
	private final long refreshTokenDays;
	private final String dummyPasswordHash;

	public AuthService(
			AppUserRepository appUserRepository,
			CustomerRepository customerRepository,
			RoleRepository roleRepository,
			RefreshTokenRepository refreshTokenRepository,
			PasswordEncoder passwordEncoder,
			JwtTokenService jwtTokenService,
			AuditService auditService,
			@Value("${security.jwt.refresh-token-days:30}") long refreshTokenDays) {
		this.appUserRepository = appUserRepository;
		this.customerRepository = customerRepository;
		this.roleRepository = roleRepository;
		this.refreshTokenRepository = refreshTokenRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtTokenService = jwtTokenService;
		this.auditService = auditService;
		this.refreshTokenDays = refreshTokenDays;
		this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
		if (refreshTokenDays < 1) {
			throw new IllegalArgumentException("Refresh-token lifetime must be positive.");
		}
	}

	@Transactional
	public AuthenticatedUserResponse register(RegisterRequest request) {
		String username = request.username().trim();
		if (username.length() < 3) {
			throw new InvalidRegistrationRequestException(
					"Username must contain at least 3 characters.");
		}
		if (appUserRepository.existsByUsernameIgnoreCase(username)) {
			throw new UsernameAlreadyExistsException();
		}
		if (appUserRepository.existsByCustomer_Id(request.customerId())) {
			throw new CustomerAlreadyRegisteredException();
		}

		Customer customer = customerRepository.findById(request.customerId())
				.orElseThrow(() -> new CustomerNotFoundException(request.customerId()));
		if (customer.getStatus() != CustomerStatus.ACTIVE) {
			throw new CustomerNotEligibleException();
		}

		Role customerRole = roleRepository.findById("CUSTOMER")
				.orElseThrow(() -> new IllegalStateException("CUSTOMER role is missing from roles."));
		AppUser user = new AppUser(
				customer, username, passwordEncoder.encode(request.password()), customerRole);
		try {
			return toResponse(appUserRepository.saveAndFlush(user));
		} catch (DataIntegrityViolationException exception) {
			String constraint = getConstraintName(exception);
			if (USERNAME_INDEX.equals(constraint)) {
				throw new UsernameAlreadyExistsException();
			}
			if (CUSTOMER_USER_CONSTRAINT.equals(constraint)) {
				throw new CustomerAlreadyRegisteredException();
			}
			throw exception;
		}
	}

	@Transactional(noRollbackFor = AuthenticationFailedException.class)
	public TokenResponse login(LoginRequest request) {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		AppUser user = appUserRepository.findByUsernameForUpdate(request.username().trim())
				.orElse(null);
		if (user == null) {
			passwordEncoder.matches(request.password(), dummyPasswordHash);
			recordLoginFailure(null, AuditEntityType.SYSTEM, null, "INVALID_CREDENTIALS");
			throw new AuthenticationFailedException();
		}

		user.resetExpiredLock(now);
		if (!user.isActiveCustomer() || user.isLockedAt(now)) {
			passwordEncoder.matches(request.password(), dummyPasswordHash);
			recordLoginFailure(
					null,
					AuditEntityType.USER,
					user.getId(),
					user.isLockedAt(now) ? "ACCOUNT_LOCKED" : "ACCOUNT_INACTIVE");
			throw new AuthenticationFailedException();
		}

		if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
			user.recordFailedLogin(now, MAX_FAILED_LOGIN_ATTEMPTS, LOCKOUT_MINUTES);
			appUserRepository.saveAndFlush(user);
			recordLoginFailure(
					null,
					AuditEntityType.USER,
					user.getId(),
					"INVALID_CREDENTIALS",
					user.getFailedLoginAttempts());
			if (user.getFailedLoginAttempts() >= MAX_FAILED_LOGIN_ATTEMPTS) {
				auditService.record(
						null,
						AuditEventType.ACCOUNT_LOCKED,
						AuditEntityType.USER,
						user.getId(),
						AuditOutcome.SUCCESS,
						"REPEATED_FAILED_LOGIN_ATTEMPTS",
						Map.of("failedLoginAttempts", user.getFailedLoginAttempts()));
			}
			throw new AuthenticationFailedException();
		}

		user.recordSuccessfulLogin(now);
		appUserRepository.saveAndFlush(user);
		TokenResponse tokens = createTokens(user, now);
		auditService.record(
				user.getId(),
				AuditEventType.LOGIN_SUCCESS,
				AuditEntityType.USER,
				user.getId(),
				AuditOutcome.SUCCESS,
				null,
				Map.of());
		return tokens;
	}

	@Transactional
	public TokenResponse refresh(String presentedToken) {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		RefreshToken oldToken = refreshTokenRepository
				.findByTokenHashForUpdate(jwtTokenService.hashRefreshToken(presentedToken))
				.orElseThrow(AuthenticationFailedException::new);
		if (!oldToken.isUsableAt(now)) {
			throw new AuthenticationFailedException();
		}

		AppUser user = oldToken.getUser();
		if (!user.isActiveCustomer() || user.isLockedAt(now)) {
			throw new AuthenticationFailedException();
		}

		oldToken.revoke(now);
		refreshTokenRepository.saveAndFlush(oldToken);
		TokenResponse tokens = createTokens(user, now);
		auditService.record(
				user.getId(),
				AuditEventType.REFRESH_TOKEN_ROTATED,
				AuditEntityType.USER,
				user.getId(),
				AuditOutcome.SUCCESS,
				null,
				Map.of());
		return tokens;
	}

	@Transactional
	public void logout(UUID authenticatedUserId, String presentedToken) {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		RefreshToken token = refreshTokenRepository
				.findByTokenHashForUpdate(jwtTokenService.hashRefreshToken(presentedToken))
				.orElseThrow(AuthenticationFailedException::new);
		if (!token.isUsableAt(now) || !token.getUser().getId().equals(authenticatedUserId)) {
			throw new AuthenticationFailedException();
		}
		token.revoke(now);
		refreshTokenRepository.saveAndFlush(token);
		auditService.record(
				authenticatedUserId,
				AuditEventType.LOGOUT_SUCCESS,
				AuditEntityType.USER,
				authenticatedUserId,
				AuditOutcome.SUCCESS,
				null,
				Map.of());
	}

	@Transactional(readOnly = true)
	public AuthenticatedUserResponse getCurrentUser(UUID userId) {
		AppUser user = appUserRepository.findById(userId)
				.orElseThrow(AuthenticationFailedException::new);
		if (!user.isActiveCustomer()) {
			throw new AuthenticationFailedException();
		}
		return toResponse(user);
	}

	private TokenResponse createTokens(AppUser user, OffsetDateTime now) {
		Instant issuedAt = now.toInstant();
		String accessToken = jwtTokenService.createAccessToken(user, issuedAt);
		String refreshToken = jwtTokenService.createRefreshToken();
		OffsetDateTime refreshExpiry = now.plusDays(refreshTokenDays);
		RefreshToken storedToken = new RefreshToken(
				user, jwtTokenService.hashRefreshToken(refreshToken), refreshExpiry);
		refreshTokenRepository.saveAndFlush(storedToken);
		return new TokenResponse(
				accessToken,
				refreshToken,
				"Bearer",
				jwtTokenService.getAccessTokenLifetimeSeconds());
	}

	private void recordLoginFailure(
			UUID actorUserId,
			AuditEntityType entityType,
			UUID entityId,
			String reason) {
		recordLoginFailure(actorUserId, entityType, entityId, reason, null);
	}

	private void recordLoginFailure(
			UUID actorUserId,
			AuditEntityType entityType,
			UUID entityId,
			String reason,
			Integer failedAttempts) {
		Map<String, Object> details = failedAttempts == null
				? Map.of()
				: Map.of("failedLoginAttempts", failedAttempts);
		auditService.record(
				actorUserId,
				AuditEventType.LOGIN_FAILURE,
				entityType,
				entityId,
				AuditOutcome.FAILURE,
				reason,
				details);
	}

	private AuthenticatedUserResponse toResponse(AppUser user) {
		Set<String> roles = user.getRoles().stream()
				.map(Role::getCode)
				.collect(Collectors.toUnmodifiableSet());
		UUID customerId = user.getCustomer() == null ? null : user.getCustomer().getId();
		return new AuthenticatedUserResponse(user.getId(), customerId, user.getUsername(), roles);
	}

	private String getConstraintName(Throwable exception) {
		Throwable cause = exception;
		while (cause != null) {
			if (cause instanceof ConstraintViolationException violation) {
				return violation.getConstraintName();
			}
			cause = cause.getCause();
		}
		return null;
	}
}
