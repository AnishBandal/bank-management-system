package banking_transaction_management_system.entity;

import java.math.BigDecimal;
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

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import banking_transaction_management_system.exception.InvalidTransactionStateException;

@Entity
@Table(name = "transactions")
public class BankTransaction {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Generated(event = EventType.INSERT)
	@Column(name = "reference_no", nullable = false, insertable = false, updatable = false)
	private Long referenceNumber;

	@Enumerated(EnumType.STRING)
	@Column(name = "transaction_type", nullable = false, length = 20, updatable = false)
	private TransactionType type;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private TransactionStatus status;

	@Column(name = "amount", nullable = false, precision = 19, scale = 2, updatable = false)
	private BigDecimal amount;

	@Column(name = "currency", nullable = false, length = 3, updatable = false)
	private String currency;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "source_account_id", nullable = false, updatable = false)
	private Account sourceAccount;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "destination_account_id", nullable = false, updatable = false)
	private Account destinationAccount;

	@Column(name = "description", length = 255, updatable = false)
	private String description;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "initiated_by_user_id", nullable = false, updatable = false)
	private AppUser initiatedByUser;

	@Column(name = "idempotency_key", nullable = false, length = 100, updatable = false)
	private String idempotencyKey;

	@Column(name = "request_hash", nullable = false, length = 64, updatable = false)
	private String requestHash;

	@Column(name = "reverses_transaction_id", updatable = false)
	private UUID reversesTransactionId;

	@Column(name = "failure_code", length = 50)
	private String failureCode;

	@Column(name = "failure_reason", length = 255)
	private String failureReason;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@Column(name = "completed_at")
	private OffsetDateTime completedAt;

	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	protected BankTransaction() {
	}

	public BankTransaction(
			TransactionType type,
			BigDecimal amount,
			String currency,
			Account sourceAccount,
			Account destinationAccount,
			String description,
			AppUser initiatedByUser,
			String idempotencyKey,
			String requestHash) {
		this(type, amount, currency, sourceAccount, destinationAccount, description,
				initiatedByUser, idempotencyKey, requestHash, null);
	}

	public BankTransaction(
			TransactionType type,
			BigDecimal amount,
			String currency,
			Account sourceAccount,
			Account destinationAccount,
			String description,
			AppUser initiatedByUser,
			String idempotencyKey,
			String requestHash,
			UUID reversesTransactionId) {
		this.type = type;
		this.status = TransactionStatus.PENDING;
		this.amount = amount;
		this.currency = currency;
		this.sourceAccount = sourceAccount;
		this.destinationAccount = destinationAccount;
		this.description = description;
		this.initiatedByUser = initiatedByUser;
		this.idempotencyKey = idempotencyKey;
		this.requestHash = requestHash;
		this.reversesTransactionId = reversesTransactionId;
		this.attemptCount = 1;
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

	public void markSuccessful() {
		ensurePending();
		status = TransactionStatus.SUCCESS;
		completedAt = OffsetDateTime.now(ZoneOffset.UTC);
	}

	public void markRejected(String code, String reason) {
		ensurePending();
		status = TransactionStatus.REJECTED;
		failureCode = code;
		failureReason = reason;
		completedAt = OffsetDateTime.now(ZoneOffset.UTC);
	}

	private void ensurePending() {
		if (status != TransactionStatus.PENDING) {
			throw new InvalidTransactionStateException(
					"Only PENDING transactions can be completed.");
		}
	}

	public UUID getId() {
		return id;
	}

	public Long getReferenceNumber() {
		return referenceNumber;
	}

	public TransactionType getType() {
		return type;
	}

	public TransactionStatus getStatus() {
		return status;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public String getCurrency() {
		return currency;
	}

	public Account getSourceAccount() {
		return sourceAccount;
	}

	public Account getDestinationAccount() {
		return destinationAccount;
	}

	public String getDescription() {
		return description;
	}

	public AppUser getInitiatedByUser() {
		return initiatedByUser;
	}

	public String getIdempotencyKey() {
		return idempotencyKey;
	}

	public String getRequestHash() {
		return requestHash;
	}

	public UUID getReversesTransactionId() {
		return reversesTransactionId;
	}

	public String getFailureCode() {
		return failureCode;
	}

	public String getFailureReason() {
		return failureReason;
	}

	public int getAttemptCount() {
		return attemptCount;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}

	public OffsetDateTime getCompletedAt() {
		return completedAt;
	}

	public OffsetDateTime getUpdatedAt() {
		return updatedAt;
	}
}
