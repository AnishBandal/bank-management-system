package banking_transaction_management_system.entity;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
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
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "app_users")
public class AppUser {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@OneToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "customer_id", unique = true)
	private Customer customer;

	@Column(name = "username", nullable = false, length = 100)
	private String username;

	@Column(name = "password_hash", nullable = false, length = 255)
	private String passwordHash;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private AppUserStatus status;

	@Column(name = "failed_login_attempts", nullable = false)
	private int failedLoginAttempts;

	@Column(name = "locked_until")
	private OffsetDateTime lockedUntil;

	@Column(name = "last_login_at")
	private OffsetDateTime lastLoginAt;

	@Column(name = "password_changed_at", nullable = false)
	private OffsetDateTime passwordChangedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	@ManyToMany(fetch = FetchType.LAZY)
	@JoinTable(
			name = "user_roles",
			joinColumns = @JoinColumn(name = "user_id"),
			inverseJoinColumns = @JoinColumn(name = "role_code"))
	private Set<Role> roles = new HashSet<>();

	protected AppUser() {
	}

	public AppUser(Customer customer, String username, String passwordHash, Role customerRole) {
		this.customer = customer;
		this.username = username;
		this.passwordHash = passwordHash;
		this.status = AppUserStatus.ACTIVE;
		this.roles.add(customerRole);
	}

	@PrePersist
	void setCreationTimestamps() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		passwordChangedAt = now;
		createdAt = now;
		updatedAt = now;
	}

	@PreUpdate
	void updateTimestamp() {
		updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
	}

	public void recordFailedLogin(OffsetDateTime now, int maximumAttempts, long lockMinutes) {
		failedLoginAttempts++;
		if (failedLoginAttempts >= maximumAttempts) {
			lockedUntil = now.plusMinutes(lockMinutes);
		}
	}

	public void recordSuccessfulLogin(OffsetDateTime now) {
		failedLoginAttempts = 0;
		lockedUntil = null;
		lastLoginAt = now;
	}

	public void resetExpiredLock(OffsetDateTime now) {
		if (lockedUntil != null && !lockedUntil.isAfter(now)) {
			failedLoginAttempts = 0;
			lockedUntil = null;
		}
	}

	public void disable() {
		status = AppUserStatus.DISABLED;
	}

	public boolean isLockedAt(OffsetDateTime now) {
		return lockedUntil != null && lockedUntil.isAfter(now);
	}

	public boolean isActiveCustomer() {
		return status == AppUserStatus.ACTIVE
				&& (customer == null || customer.getStatus() == CustomerStatus.ACTIVE);
	}

	public UUID getId() {
		return id;
	}

	public Customer getCustomer() {
		return customer;
	}

	public String getUsername() {
		return username;
	}

	public String getPasswordHash() {
		return passwordHash;
	}

	public AppUserStatus getStatus() {
		return status;
	}

	public int getFailedLoginAttempts() {
		return failedLoginAttempts;
	}

	public OffsetDateTime getLockedUntil() {
		return lockedUntil;
	}

	public OffsetDateTime getLastLoginAt() {
		return lastLoginAt;
	}

	public Set<Role> getRoles() {
		return Set.copyOf(roles);
	}
}
