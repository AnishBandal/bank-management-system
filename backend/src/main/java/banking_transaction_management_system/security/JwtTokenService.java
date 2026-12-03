package banking_transaction_management_system.security;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Component;

import banking_transaction_management_system.entity.AppUser;

@Component
public class JwtTokenService {

	private static final SecureRandom RANDOM = new SecureRandom();

	private final JwtEncoder jwtEncoder;
	private final long accessTokenMinutes;

	public JwtTokenService(
			JwtEncoder jwtEncoder,
			@Value("${security.jwt.access-token-minutes:15}") long accessTokenMinutes) {
		this.jwtEncoder = jwtEncoder;
		this.accessTokenMinutes = accessTokenMinutes;
		if (accessTokenMinutes < 1) {
			throw new IllegalArgumentException("JWT access-token lifetime must be positive.");
		}
	}

	public String createAccessToken(AppUser user, Instant issuedAt) {
		Instant expiresAt = issuedAt.plusSeconds(accessTokenMinutes * 60);
		List<String> roles = user.getRoles().stream()
				.map(role -> role.getCode())
				.sorted()
				.toList();

		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer("btms")
				.subject(user.getId().toString())
				.issuedAt(issuedAt)
				.expiresAt(expiresAt)
				.claim("roles", roles)
				.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
		return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

	public String createRefreshToken() {
		byte[] tokenBytes = new byte[32];
		RANDOM.nextBytes(tokenBytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
	}

	public String hashRefreshToken(String refreshToken) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(refreshToken.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available.", exception);
		}
	}

	public long getAccessTokenLifetimeSeconds() {
		return accessTokenMinutes * 60;
	}
}
