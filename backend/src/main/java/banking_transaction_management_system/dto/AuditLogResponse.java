package banking_transaction_management_system.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.entity.AuditOutcome;

public record AuditLogResponse(
		Long id,
		OffsetDateTime occurredAt,
		UUID actorUserId,
		String eventType,
		AuditEntityType entityType,
		UUID entityId,
		AuditOutcome outcome,
		String reason,
		Map<String, Object> details,
		String ipAddress,
		String correlationId) {
}
