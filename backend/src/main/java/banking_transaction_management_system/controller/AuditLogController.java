package banking_transaction_management_system.controller;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import banking_transaction_management_system.dto.AuditLogPageResponse;
import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.service.AuditService;

@RestController
@RequestMapping("/api/admin/audit-logs")
public class AuditLogController {

	private final AuditService auditService;

	public AuditLogController(AuditService auditService) {
		this.auditService = auditService;
	}

	@GetMapping
	public AuditLogPageResponse getAuditLogs(
			@RequestParam(required = false) String eventType,
			@RequestParam(required = false) AuditEntityType entityType,
			@RequestParam(required = false) UUID actorUserId,
			@RequestParam(required = false) LocalDate fromDate,
			@RequestParam(required = false) LocalDate toDate,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		return auditService.getAuditLogs(
				eventType, entityType, actorUserId, fromDate, toDate, page, size);
	}
}
