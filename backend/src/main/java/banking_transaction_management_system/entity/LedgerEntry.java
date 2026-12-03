package banking_transaction_management_system.entity;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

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
import jakarta.persistence.Table;

@Entity
@Table(name = "ledger_entries")
public class LedgerEntry {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id", nullable = false, updatable = false)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "transaction_id", nullable = false, updatable = false)
	private BankTransaction transaction;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "account_id", nullable = false, updatable = false)
	private Account account;

	@Enumerated(EnumType.STRING)
	@Column(name = "entry_side", nullable = false, length = 6, updatable = false)
	private LedgerEntrySide side;

	@Column(name = "amount", nullable = false, precision = 19, scale = 2, updatable = false)
	private BigDecimal amount;

	@Column(name = "currency", nullable = false, length = 3, updatable = false)
	private String currency;

	@Column(name = "balance_after", nullable = false, precision = 19, scale = 2, updatable = false)
	private BigDecimal balanceAfter;

	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	protected LedgerEntry() {
	}

	public LedgerEntry(
			BankTransaction transaction,
			Account account,
			LedgerEntrySide side,
			BigDecimal amount,
			String currency,
			BigDecimal balanceAfter) {
		this.transaction = transaction;
		this.account = account;
		this.side = side;
		this.amount = amount;
		this.currency = currency;
		this.balanceAfter = balanceAfter;
	}

	@PrePersist
	void setCreationTimestamp() {
		createdAt = OffsetDateTime.now(ZoneOffset.UTC);
	}

	public Long getId() {
		return id;
	}

	public BankTransaction getTransaction() {
		return transaction;
	}

	public Account getAccount() {
		return account;
	}

	public LedgerEntrySide getSide() {
		return side;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public String getCurrency() {
		return currency;
	}

	public BigDecimal getBalanceAfter() {
		return balanceAfter;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}
}
