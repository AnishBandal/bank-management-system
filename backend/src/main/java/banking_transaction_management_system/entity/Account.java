package banking_transaction_management_system.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import banking_transaction_management_system.exception.InvalidAccountStateException;

@Entity
@Table(name = "accounts")
public class Account {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "account_number", nullable = false, length = 18, unique = true)
	private String accountNumber;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "customer_id")
	private Customer customer;

	@Enumerated(EnumType.STRING)
	@Column(name = "account_type_code", nullable = false, length = 30)
	private AccountType accountType;

	@Column(name = "currency", nullable = false, length = 3)
	private String currency;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private AccountStatus status;

	@Column(name = "balance", nullable = false, precision = 19, scale = 2)
	private BigDecimal balance;

	@Version
	@Column(name = "version", nullable = false)
	private long version;

	@Column(name = "opened_on", nullable = false)
	private LocalDate openedOn;

	@Column(name = "closed_at")
	private OffsetDateTime closedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	protected Account() {
	}

	public Account(
			String accountNumber,
			Customer customer,
			AccountType accountType,
			String currency) {
		this.accountNumber = accountNumber;
		this.customer = customer;
		this.accountType = accountType;
		this.currency = currency;
		this.status = AccountStatus.ACTIVE;
		this.balance = BigDecimal.ZERO;
		this.openedOn = LocalDate.now(ZoneOffset.UTC);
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

	public void freeze() {
		if (status != AccountStatus.ACTIVE) {
			throw new InvalidAccountStateException("Only ACTIVE accounts can be frozen.");
		}
		status = AccountStatus.FROZEN;
	}

	public void activate() {
		if (status != AccountStatus.FROZEN && status != AccountStatus.INACTIVE) {
			throw new InvalidAccountStateException(
					"Only FROZEN or INACTIVE accounts can be activated.");
		}
		status = AccountStatus.ACTIVE;
	}

	public void close() {
		if (status == AccountStatus.CLOSED) {
			throw new InvalidAccountStateException("A CLOSED account cannot be closed again.");
		}
		if (balance.compareTo(BigDecimal.ZERO) != 0) {
			throw new InvalidAccountStateException(
					"An account can be closed only when its balance is zero.");
		}
		status = AccountStatus.CLOSED;
		closedAt = OffsetDateTime.now(ZoneOffset.UTC);
	}

	public void applyBalanceChange(BigDecimal change) {
		BigDecimal updatedBalance = balance.add(change);
		if (accountType != AccountType.SYSTEM && updatedBalance.signum() < 0) {
			throw new IllegalStateException("A customer account balance cannot be negative.");
		}
		balance = updatedBalance;
	}

	public UUID getId() {
		return id;
	}

	public String getAccountNumber() {
		return accountNumber;
	}

	public Customer getCustomer() {
		return customer;
	}

	public AccountType getAccountType() {
		return accountType;
	}

	public String getCurrency() {
		return currency;
	}

	public AccountStatus getStatus() {
		return status;
	}

	public BigDecimal getBalance() {
		return balance;
	}

	public long getVersion() {
		return version;
	}

	public LocalDate getOpenedOn() {
		return openedOn;
	}

	public OffsetDateTime getClosedAt() {
		return closedAt;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}

	public OffsetDateTime getUpdatedAt() {
		return updatedAt;
	}
}
