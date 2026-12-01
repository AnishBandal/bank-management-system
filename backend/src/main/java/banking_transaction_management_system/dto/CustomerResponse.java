package banking_transaction_management_system.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import banking_transaction_management_system.entity.CustomerStatus;

public record CustomerResponse(
		UUID id,
		String firstName,
		String lastName,
		String email,
		String phoneNumber,
		LocalDate dateOfBirth,
		String addressLine1,
		String addressLine2,
		String city,
		String stateRegion,
		String postalCode,
		String countryCode,
		CustomerStatus status,
		OffsetDateTime createdAt,
		OffsetDateTime updatedAt) {
}
