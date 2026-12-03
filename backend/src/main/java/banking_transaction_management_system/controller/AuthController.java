package banking_transaction_management_system.controller;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import banking_transaction_management_system.dto.AuthenticatedUserResponse;
import banking_transaction_management_system.dto.LoginRequest;
import banking_transaction_management_system.dto.LogoutRequest;
import banking_transaction_management_system.dto.RefreshTokenRequest;
import banking_transaction_management_system.dto.RegisterRequest;
import banking_transaction_management_system.dto.TokenResponse;
import banking_transaction_management_system.service.AuthService;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final AuthService authService;

	public AuthController(AuthService authService) {
		this.authService = authService;
	}

	@PostMapping("/register")
	public ResponseEntity<AuthenticatedUserResponse> register(
			@Valid @RequestBody RegisterRequest request) {
		AuthenticatedUserResponse user = authService.register(request);
		return ResponseEntity.status(HttpStatus.CREATED).body(user);
	}

	@PostMapping("/login")
	public TokenResponse login(@Valid @RequestBody LoginRequest request) {
		return authService.login(request);
	}

	@PostMapping("/refresh")
	public TokenResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
		return authService.refresh(request.refreshToken());
	}

	@PostMapping("/logout")
	public ResponseEntity<Void> logout(
			@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody LogoutRequest request) {
		authService.logout(UUID.fromString(jwt.getSubject()), request.refreshToken());
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/me")
	public AuthenticatedUserResponse getCurrentUser(@AuthenticationPrincipal Jwt jwt) {
		return authService.getCurrentUser(UUID.fromString(jwt.getSubject()));
	}
}
