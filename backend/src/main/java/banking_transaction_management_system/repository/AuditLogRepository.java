package banking_transaction_management_system.repository;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.entity.AuditLog;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

	@Query("""
			select auditLog
			from AuditLog auditLog
			where (:filterEventType = false or auditLog.eventType = :eventType)
			  and (:filterEntityType = false or auditLog.entityType = :entityType)
			  and (:filterActor = false or auditLog.actorUserId = :actorUserId)
			  and (:filterFrom = false or auditLog.occurredAt >= :fromInclusive)
			  and (:filterTo = false or auditLog.occurredAt < :toExclusive)
			""")
	Page<AuditLog> findAuditLogs(
			@Param("filterEventType") boolean filterEventType,
			@Param("eventType") String eventType,
			@Param("filterEntityType") boolean filterEntityType,
			@Param("entityType") AuditEntityType entityType,
			@Param("filterActor") boolean filterActor,
			@Param("actorUserId") UUID actorUserId,
			@Param("filterFrom") boolean filterFrom,
			@Param("fromInclusive") OffsetDateTime fromInclusive,
			@Param("filterTo") boolean filterTo,
			@Param("toExclusive") OffsetDateTime toExclusive,
			Pageable pageable);

}
