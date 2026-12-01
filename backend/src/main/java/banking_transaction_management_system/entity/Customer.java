package banking_transaction_management_system.entity;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "customers")
public class Customer {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "first_name", nullable = false, length = 100)
	private String firstName;

	@Column(name = "last_name", nullable = false, length = 100)
	private String lastName;

	@Column(name = "email", nullable = false, length = 254)
	private String email;

	@Column(name = "phone_number", nullable = false, length = 16)
	private String phoneNumber;

	@Column(name = "date_of_birth", nullable = false)
	private LocalDate dateOfBirth;

	@Column(name = "address_line1", length = 200)
	private String addressLine1;

	@Column(name = "address_line2", length = 200)
	private String addressLine2;

	@Column(name = "city", length = 100)
	private String city;

	@Column(name = "state_region", length = 100)
	private String stateRegion;

	@Column(name = "postal_code", length = 20)
	private String postalCode;

	@Column(name = "country_code", length = 2)
	private String countryCode;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private CustomerStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	protected Customer() {
	}

	public Customer(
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
			String countryCode) {
		this.firstName = firstName;
		this.lastName = lastName;
		this.email = email;
		this.phoneNumber = phoneNumber;
		this.dateOfBirth = dateOfBirth;
		this.addressLine1 = addressLine1;
		this.addressLine2 = addressLine2;
		this.city = city;
		this.stateRegion = stateRegion;
		this.postalCode = postalCode;
		this.countryCode = countryCode;
		this.status = CustomerStatus.ACTIVE;
	}

	@PrePersist
	void setCreationTimestamps() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		createdAt = now;
		updatedAt = now;
	}

	@PreUpdate
	void updateTimestamp() {
		updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
	}

	public void updateDetails(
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
			String countryCode) {
		this.firstName = firstName;
		this.lastName = lastName;
		this.email = email;
		this.phoneNumber = phoneNumber;
		this.dateOfBirth = dateOfBirth;
		this.addressLine1 = addressLine1;
		this.addressLine2 = addressLine2;
		this.city = city;
		this.stateRegion = stateRegion;
		this.postalCode = postalCode;
		this.countryCode = countryCode;
	}

	public void updateStatus(CustomerStatus status) {
		this.status = status;
	}

	public UUID getId() {
		return id;
	}

	public String getFirstName() {
		return firstName;
	}

	public String getLastName() {
		return lastName;
	}

	public String getEmail() {
		return email;
	}

	public String getPhoneNumber() {
		return phoneNumber;
	}

	public LocalDate getDateOfBirth() {
		return dateOfBirth;
	}

	public String getAddressLine1() {
		return addressLine1;
	}

	public String getAddressLine2() {
		return addressLine2;
	}

	public String getCity() {
		return city;
	}

	public String getStateRegion() {
		return stateRegion;
	}

	public String getPostalCode() {
		return postalCode;
	}

	public String getCountryCode() {
		return countryCode;
	}

	public CustomerStatus getStatus() {
		return status;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}

	public OffsetDateTime getUpdatedAt() {
		return updatedAt;
	}
}
