package banking_transaction_management_system.service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.AuditLogPageResponse;
import banking_transaction_management_system.dto.AuditLogResponse;
import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.entity.AuditEventType;
import banking_transaction_management_system.entity.AuditLog;
import banking_transaction_management_system.entity.AuditOutcome;
import banking_transaction_management_system.exception.InvalidAuditLogRequestException;
import banking_transaction_management_system.repository.AuditLogRepository;

@Service
public class AuditService {

	private static final int MAX_PAGE_SIZE = 100;
	private static final Set<String> SAFE_DETAIL_KEYS = Set.of(
			"method",
			"failedLoginAttempts",
			"fromStatus",
			"toStatus",
			"accountType",
			"currency",
			"transactionType",
			"amount",
			"failureCode",
			"originalTransactionId");

	private final AuditLogRepository auditLogRepository;

	public AuditService(AuditLogRepository auditLogRepository) {
		this.auditLogRepository = auditLogRepository;
	}

	@Transactional
	public void record(
			UUID actorUserId,
			AuditEventType eventType,
			AuditEntityType entityType,
			UUID entityId,
			AuditOutcome outcome,
			String reason,
			Map<String, Object> details) {
		append(actorUserId, eventType, entityType, entityId, outcome, reason, details);
	}

	@Transactional
	public void recordSecurityAccessAttempt(
			String actorSubject,
			boolean authenticated,
			String method) {
		UUID actorUserId = parseActorId(actorSubject);
		AuditEventType eventType = authenticated
				? AuditEventType.ACCESS_DENIED
				: AuditEventType.UNAUTHENTICATED_ACCESS;
		AuditOutcome outcome = authenticated ? AuditOutcome.REJECTED : AuditOutcome.FAILURE;
		String reason = authenticated ? "INSUFFICIENT_PRIVILEGE" : "AUTHENTICATION_REQUIRED";
		append(
				actorUserId,
				eventType,
				AuditEntityType.SYSTEM,
				null,
				outcome,
				reason,
				Map.of("method", method));
	}

	@Transactional(readOnly = true)
	public AuditLogPageResponse getAuditLogs(
			String eventType,
			AuditEntityType entityType,
			UUID actorUserId,
			LocalDate fromDate,
			LocalDate toDate,
			int page,
			int size) {
		validateFilters(eventType, fromDate, toDate, page, size);
		OffsetDateTime fromInclusive = fromDate == null
				? null
				: fromDate.atStartOfDay().atOffset(ZoneOffset.UTC);
		OffsetDateTime toExclusive = toDate == null
				? null
				: toDate.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);
		Page<AuditLogResponse> results = auditLogRepository.findAuditLogs(
						eventType != null,
						eventType,
						entityType != null,
						entityType,
						actorUserId != null,
						actorUserId,
						fromInclusive != null,
						fromInclusive,
						toExclusive != null,
						toExclusive,
						PageRequest.of(page, size, Sort.by(
								Sort.Order.desc("occurredAt"), Sort.Order.desc("id"))))
				.map(this::toResponse);
		return new AuditLogPageResponse(
				results.getContent(),
				results.getNumber(),
				results.getSize(),
				results.getTotalElements(),
				results.getTotalPages());
	}

	private void append(
			UUID actorUserId,
			AuditEventType eventType,
			AuditEntityType entityType,
			UUID entityId,
			AuditOutcome outcome,
			String reason,
			Map<String, Object> details) {
		if (eventType == null || entityType == null || outcome == null) {
			throw new IllegalArgumentException("Audit event fields must not be null.");
		}
		auditLogRepository.saveAndFlush(new AuditLog(
				actorUserId,
				eventType.name(),
				entityType,
				entityId,
				outcome,
				reason,
				sanitizeDetails(details),
				null,
				null));
	}

	private void validateFilters(
			String eventType,
			LocalDate fromDate,
			LocalDate toDate,
			int page,
			int size) {
		if (eventType != null
				&& !eventType.matches("[A-Z][A-Z_]{0,49}")) {
			throw new InvalidAuditLogRequestException(
					"Event type must contain uppercase letters and underscores only.");
		}
		if (page < 0) {
			throw new InvalidAuditLogRequestException("Page must be zero or greater.");
		}
		if (size < 1 || size > MAX_PAGE_SIZE) {
			throw new InvalidAuditLogRequestException(
					"Page size must be between 1 and " + MAX_PAGE_SIZE + ".");
		}
		if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
			throw new InvalidAuditLogRequestException(
					"fromDate must not be later than toDate.");
		}
		if (toDate != null) {
			try {
				toDate.plusDays(1);
			} catch (DateTimeException exception) {
				throw new InvalidAuditLogRequestException("toDate is outside the supported range.");
			}
		}
	}

	private Map<String, Object> sanitizeDetails(Map<String, Object> details) {
		if (details == null || details.isEmpty()) {
			return Map.of();
		}
		Map<String, Object> safeDetails = new LinkedHashMap<>();
		details.forEach((key, value) -> {
			if (SAFE_DETAIL_KEYS.contains(key)
					&& (value instanceof String
							|| value instanceof Number
							|| value instanceof Boolean)) {
				safeDetails.put(key, value);
			}
		});
		return Map.copyOf(safeDetails);
	}

	private AuditLogResponse toResponse(AuditLog auditLog) {
		return new AuditLogResponse(
				auditLog.getId(),
				auditLog.getOccurredAt(),
				auditLog.getActorUserId(),
				auditLog.getEventType(),
				auditLog.getEntityType(),
				auditLog.getEntityId(),
				auditLog.getOutcome(),
				auditLog.getReason(),
				sanitizeDetails(auditLog.getDetails()),
				auditLog.getIpAddress() == null
						? null : auditLog.getIpAddress().getHostAddress(),
				auditLog.getCorrelationId());
	}

	private UUID parseActorId(String actorSubject) {
		if (actorSubject == null || actorSubject.isBlank()) {
			return null;
		}
		try {
			return UUID.fromString(actorSubject);
		} catch (IllegalArgumentException exception) {
			return null;
		}
	}
}
