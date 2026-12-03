package banking_transaction_management_system.dto;

public record TokenResponse(
		String accessToken,
		String refreshToken,
		String tokenType,
		long expiresIn) {
}
