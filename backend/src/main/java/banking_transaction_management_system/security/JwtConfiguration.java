package banking_transaction_management_system.security;

import java.util.Base64;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

@Configuration
public class JwtConfiguration {

	@Bean
	SecretKey jwtSigningKey(@Value("${security.jwt.secret}") String encodedSecret) {
		try {
			byte[] secretBytes = Base64.getDecoder().decode(encodedSecret);
			if (secretBytes.length < 32) {
				throw new IllegalArgumentException("JWT secret must be at least 32 bytes.");
			}
			return new SecretKeySpec(secretBytes, "HmacSHA256");
		} catch (IllegalArgumentException exception) {
			throw new IllegalStateException(
					"BTMS_JWT_SECRET must contain a Base64-encoded secret of at least 32 bytes.",
					exception);
		}
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
		return new NimbusJwtEncoder(new ImmutableSecret<>(jwtSigningKey));
	}

	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtSigningKey) {
		return NimbusJwtDecoder.withSecretKey(jwtSigningKey)
				.macAlgorithm(MacAlgorithm.HS256)
				.build();
	}
}
