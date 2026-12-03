package banking_transaction_management_system.dto;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
		@NotNull UUID customerId,
		@NotBlank @Size(max = 100) String username,
		@NotBlank @Size(min = 12, max = 72) String password) {

	@AssertTrue(message = "username must contain at least 3 non-whitespace characters")
	public boolean isUsernameLongEnoughWhenTrimmed() {
		return username == null || username.trim().length() >= 3;
	}

	@AssertTrue(message = "password must not exceed 72 UTF-8 bytes")
	public boolean isPasswordWithinBcryptLimit() {
		return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
	}
}
