package banking_transaction_management_system.security;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.UUID;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import banking_transaction_management_system.entity.AppUser;
import banking_transaction_management_system.repository.AppUserRepository;

@Component
public class ActiveUserJwtAuthenticationConverter
		implements Converter<Jwt, JwtAuthenticationToken> {

	private final AppUserRepository appUserRepository;

	public ActiveUserJwtAuthenticationConverter(AppUserRepository appUserRepository) {
		this.appUserRepository = appUserRepository;
	}

	@Override
	public JwtAuthenticationToken convert(Jwt jwt) {
		UUID userId;
		try {
			userId = UUID.fromString(jwt.getSubject());
		} catch (IllegalArgumentException exception) {
			throw new BadCredentialsException("Invalid access token.");
		}

		AppUser user = appUserRepository.findWithRolesAndCustomerById(userId)
				.filter(AppUser::isActiveCustomer)
				.filter(currentUser -> !currentUser.isLockedAt(
						OffsetDateTime.now(ZoneOffset.UTC)))
				.orElseThrow(() -> new BadCredentialsException("Invalid access token."));
		Collection<GrantedAuthority> authorities = user.getRoles().stream()
				.map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role.getCode()))
				.toList();

		return new JwtAuthenticationToken(jwt, authorities, userId.toString());
	}
}
