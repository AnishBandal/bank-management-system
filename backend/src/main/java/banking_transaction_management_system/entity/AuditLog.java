package banking_transaction_management_system.entity;

import java.net.InetAddress;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "audit_logs")
public class AuditLog {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id", nullable = false, updatable = false)
	private Long id;

	@Generated(event = EventType.INSERT)
	@Column(name = "occurred_at", nullable = false, insertable = false, updatable = false)
	private OffsetDateTime occurredAt;

	@Column(name = "actor_user_id", updatable = false)
	private UUID actorUserId;

	@Column(name = "event_type", nullable = false, length = 50, updatable = false)
	private String eventType;

	@Enumerated(EnumType.STRING)
	@Column(name = "entity_type", nullable = false, length = 30, updatable = false)
	private AuditEntityType entityType;

	@Column(name = "entity_id", updatable = false)
	private UUID entityId;

	@Enumerated(EnumType.STRING)
	@Column(name = "outcome", nullable = false, length = 10, updatable = false)
	private AuditOutcome outcome;

	@Column(name = "reason", length = 255, updatable = false)
	private String reason;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "details", nullable = false, columnDefinition = "jsonb", updatable = false)
	private Map<String, Object> details = Map.of();

	@JdbcTypeCode(SqlTypes.INET)
	@Column(name = "ip_address", columnDefinition = "inet", updatable = false)
	private InetAddress ipAddress;

	@Column(name = "correlation_id", length = 64, updatable = false)
	private String correlationId;

	protected AuditLog() {
	}

	public AuditLog(
			UUID actorUserId,
			String eventType,
			AuditEntityType entityType,
			UUID entityId,
			AuditOutcome outcome,
			String reason,
			Map<String, Object> details,
			InetAddress ipAddress,
			String correlationId) {
		this.actorUserId = actorUserId;
		this.eventType = eventType;
		this.entityType = entityType;
		this.entityId = entityId;
		this.outcome = outcome;
		this.reason = reason;
		this.details = Map.copyOf(details);
		this.ipAddress = ipAddress;
		this.correlationId = correlationId;
	}

	public Long getId() {
		return id;
	}

	public OffsetDateTime getOccurredAt() {
		return occurredAt;
	}

	public UUID getActorUserId() {
		return actorUserId;
	}

	public String getEventType() {
		return eventType;
	}

	public AuditEntityType getEntityType() {
		return entityType;
	}

	public UUID getEntityId() {
		return entityId;
	}

	public AuditOutcome getOutcome() {
		return outcome;
	}

	public String getReason() {
		return reason;
	}

	public Map<String, Object> getDetails() {
		return details;
	}

	public InetAddress getIpAddress() {
		return ipAddress;
	}

	public String getCorrelationId() {
		return correlationId;
	}
}
