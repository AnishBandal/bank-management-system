package banking_transaction_management_system.dto;

import java.time.LocalDate;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateCustomerRequest(
		@NotBlank @Size(max = 100) String firstName,
		@NotBlank @Size(max = 100) String lastName,
		@NotBlank @Email @Size(max = 254) String email,
		@NotBlank @Pattern(regexp = "^\\+[1-9][0-9 ().-]{7,30}$") String phoneNumber,
		@NotNull @Past LocalDate dateOfBirth,
		@Size(max = 200) String addressLine1,
		@Size(max = 200) String addressLine2,
		@Size(max = 100) String city,
		@Size(max = 100) String stateRegion,
		@Size(max = 20) String postalCode,
		@Pattern(regexp = "^[A-Z]{2}$") String countryCode) {

	@AssertTrue(message = "dateOfBirth must be on or after 1900-01-01")
	public boolean isDateOfBirthOnOrAfter1900() {
		return dateOfBirth == null || !dateOfBirth.isBefore(LocalDate.of(1900, 1, 1));
	}
}
