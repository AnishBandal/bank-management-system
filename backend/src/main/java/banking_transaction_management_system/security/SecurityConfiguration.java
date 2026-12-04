package banking_transaction_management_system.security;

import java.io.IOException;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

import banking_transaction_management_system.service.AuditService;

@Configuration
public class SecurityConfiguration {

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder(12);
	}

	@Bean
	SecurityFilterChain securityFilterChain(
			HttpSecurity http,
			ActiveUserJwtAuthenticationConverter activeUserJwtAuthenticationConverter,
			AuditService auditService)
			throws Exception {
		http
				.csrf(AbstractHttpConfigurer::disable)
				.sessionManagement(session ->
						session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(authorize -> authorize
						.requestMatchers("/api/status").permitAll()
						.requestMatchers(HttpMethod.POST,
								"/api/auth/register", "/api/auth/login", "/api/auth/refresh")
						.permitAll()
						.requestMatchers("/api/auth/me", "/api/auth/logout").authenticated()
						.requestMatchers(HttpMethod.POST,
								"/api/transactions/deposit",
								"/api/transactions/withdrawal",
								"/api/transactions/transfer",
								"/api/transactions/*/reverse")
						.hasRole("CUSTOMER")
						.requestMatchers(HttpMethod.GET, "/api/transactions/**")
						.hasAnyRole("ADMIN", "CUSTOMER")
						.requestMatchers("/api/admin/**").hasRole("ADMIN")
						.requestMatchers(HttpMethod.GET, "/api/accounts")
						.hasRole("ADMIN")
						.requestMatchers(HttpMethod.GET,
								"/api/accounts/**", "/api/customers/*/accounts")
						.hasAnyRole("ADMIN", "CUSTOMER")
						.requestMatchers("/api/accounts", "/api/accounts/**")
						.hasRole("ADMIN")
						.requestMatchers("/api/customers/*/accounts")
						.hasAnyRole("ADMIN", "CUSTOMER")
						.requestMatchers("/api/customers/**").hasRole("ADMIN")
						.anyRequest().authenticated())
				.exceptionHandling(exceptions -> exceptions
						.authenticationEntryPoint((request, response, exception) -> {
							auditAccessAttempt(auditService, request.getMethod(), false);
							writeError(response, 401,
									"Authentication is required.");
						})
						.accessDeniedHandler((request, response, exception) -> {
							auditAccessAttempt(auditService, request.getMethod(), true);
							writeError(response, 403,
									"You do not have permission to access this resource.");
						}))
				.oauth2ResourceServer(resourceServer -> resourceServer
						.jwt(jwt -> jwt.jwtAuthenticationConverter(activeUserJwtAuthenticationConverter)));
		return http.build();
	}

	private static void auditAccessAttempt(
			AuditService auditService,
			String method,
			boolean authenticated) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		String actorSubject = authentication == null
				|| authentication instanceof AnonymousAuthenticationToken
				? null
				: authentication.getName();
		auditService.recordSecurityAccessAttempt(actorSubject, authenticated, method);
	}

	private static void writeError(
			jakarta.servlet.http.HttpServletResponse response,
			int status,
			String message) throws IOException {
		response.setStatus(status);
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.getWriter().write("{\"message\":\"" + message + "\",\"errors\":{}}");
	}
}
