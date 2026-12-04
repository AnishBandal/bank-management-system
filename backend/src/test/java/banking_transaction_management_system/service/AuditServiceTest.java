package banking_transaction_management_system.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.entity.AuditEventType;
import banking_transaction_management_system.entity.AuditLog;
import banking_transaction_management_system.entity.AuditOutcome;
import banking_transaction_management_system.exception.InvalidAuditLogRequestException;
import banking_transaction_management_system.repository.AuditLogRepository;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

	@Mock
	private AuditLogRepository auditLogRepository;

	@InjectMocks
	private AuditService auditService;

	@Test
	void recordStoresOnlyAllowlistedMetadata() {
		UUID actorUserId = UUID.randomUUID();
		UUID entityId = UUID.randomUUID();
		when(auditLogRepository.saveAndFlush(any(AuditLog.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));

		auditService.record(
				actorUserId,
				AuditEventType.LOGIN_FAILURE,
				AuditEntityType.USER,
				entityId,
				AuditOutcome.FAILURE,
				"INVALID_CREDENTIALS",
				Map.of(
						"failedLoginAttempts", 2,
						"amount", "25.00",
						"password", "never-store-this",
						"accessToken", "never-store-this-either"));

		ArgumentCaptor<AuditLog> auditLogCaptor = ArgumentCaptor.forClass(AuditLog.class);
		verify(auditLogRepository).saveAndFlush(auditLogCaptor.capture());
		AuditLog auditLog = auditLogCaptor.getValue();
		assertEquals(actorUserId, auditLog.getActorUserId());
		assertEquals(entityId, auditLog.getEntityId());
		assertEquals(Map.of("failedLoginAttempts", 2, "amount", "25.00"),
				auditLog.getDetails());
	}

	@Test
	void invalidPageSizeIsRejectedBeforeQueryingRepository() {
		assertThrows(
				InvalidAuditLogRequestException.class,
				() -> auditService.getAuditLogs(
						null, null, null, null, null, 0, 101));

		verifyNoInteractions(auditLogRepository);
	}

	@Test
	void unauthenticatedAccessEventsDoNotAssignAnActor() {
		when(auditLogRepository.saveAndFlush(any(AuditLog.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));

		auditService.recordSecurityAccessAttempt(null, false, "GET");

		ArgumentCaptor<AuditLog> auditLogCaptor = ArgumentCaptor.forClass(AuditLog.class);
		verify(auditLogRepository).saveAndFlush(auditLogCaptor.capture());
		AuditLog auditLog = auditLogCaptor.getValue();
		assertEquals(AuditEventType.UNAUTHENTICATED_ACCESS.name(), auditLog.getEventType());
		assertEquals(AuditEntityType.SYSTEM, auditLog.getEntityType());
		assertEquals(AuditOutcome.FAILURE, auditLog.getOutcome());
		assertNull(auditLog.getActorUserId());
		assertEquals(Map.of("method", "GET"), auditLog.getDetails());
	}
}
