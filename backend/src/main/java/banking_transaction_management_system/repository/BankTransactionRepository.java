package banking_transaction_management_system.repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import banking_transaction_management_system.dto.TransactionDetailsResponse;
import banking_transaction_management_system.dto.TransactionHistoryItem;
import banking_transaction_management_system.entity.AccountType;
import banking_transaction_management_system.entity.BankTransaction;
import banking_transaction_management_system.entity.TransactionStatus;
import banking_transaction_management_system.entity.TransactionType;

public interface BankTransactionRepository
		extends JpaRepository<BankTransaction, UUID> {

	Optional<BankTransaction> findByInitiatedByUser_IdAndIdempotencyKey(
			UUID userId,
			String idempotencyKey);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select tx from BankTransaction tx where tx.id = :transactionId")
	Optional<BankTransaction> findByIdForUpdate(
			@Param("transactionId") UUID transactionId);

	boolean existsByReversesTransactionIdAndStatus(
			UUID reversesTransactionId,
			TransactionStatus status);

	long countByInitiatedByUser_IdAndIdempotencyKey(UUID userId, String idempotencyKey);

	@Query(value = """
			select new banking_transaction_management_system.dto.TransactionHistoryItem(
				tx.id,
				tx.type,
				tx.status,
				tx.amount,
				tx.currency,
				tx.description,
				tx.createdAt,
				tx.updatedAt,
				case when tx.status =
						banking_transaction_management_system.entity.TransactionStatus.SUCCESS
						and tx.sourceAccount.id = :accountId
					then tx.amount else null end,
				case when tx.status =
						banking_transaction_management_system.entity.TransactionStatus.SUCCESS
						and tx.destinationAccount.id = :accountId
					then tx.amount else null end
			)
			from BankTransaction tx
			where (tx.sourceAccount.id = :accountId
					or tx.destinationAccount.id = :accountId)
			  and (:hasFrom = false or tx.createdAt >= :fromInclusive)
			  and (:hasTo = false or tx.createdAt < :toExclusive)
			  and (:hasType = false or tx.type = :type)
			  and (:hasStatus = false or tx.status = :status)
			order by tx.createdAt desc, tx.id desc
			""",
			countQuery = """
			select count(tx.id)
			from BankTransaction tx
			where (tx.sourceAccount.id = :accountId
					or tx.destinationAccount.id = :accountId)
			  and (:hasFrom = false or tx.createdAt >= :fromInclusive)
			  and (:hasTo = false or tx.createdAt < :toExclusive)
			  and (:hasType = false or tx.type = :type)
			  and (:hasStatus = false or tx.status = :status)
			""")
	Page<TransactionHistoryItem> findAccountHistory(
			@Param("accountId") UUID accountId,
			@Param("hasFrom") boolean hasFrom,
			@Param("fromInclusive") OffsetDateTime fromInclusive,
			@Param("hasTo") boolean hasTo,
			@Param("toExclusive") OffsetDateTime toExclusive,
			@Param("hasType") boolean hasType,
			@Param("type") TransactionType type,
			@Param("hasStatus") boolean hasStatus,
			@Param("status") TransactionStatus status,
			Pageable pageable);

	@Query("""
			select new banking_transaction_management_system.dto.TransactionHistoryItem(
				tx.id,
				tx.type,
				tx.status,
				tx.amount,
				tx.currency,
				tx.description,
				tx.createdAt,
				tx.updatedAt,
				case when tx.status =
						banking_transaction_management_system.entity.TransactionStatus.SUCCESS
						and tx.sourceAccount.id = :accountId
					then tx.amount else null end,
				case when tx.status =
						banking_transaction_management_system.entity.TransactionStatus.SUCCESS
						and tx.destinationAccount.id = :accountId
					then tx.amount else null end
			)
			from BankTransaction tx
			where (tx.sourceAccount.id = :accountId
					or tx.destinationAccount.id = :accountId)
			  and (:hasFrom = false or tx.createdAt >= :fromInclusive)
			  and (:hasTo = false or tx.createdAt < :toExclusive)
			order by tx.createdAt desc, tx.id desc
			""")
	Slice<TransactionHistoryItem> findAccountStatementRows(
			@Param("accountId") UUID accountId,
			@Param("hasFrom") boolean hasFrom,
			@Param("fromInclusive") OffsetDateTime fromInclusive,
			@Param("hasTo") boolean hasTo,
			@Param("toExclusive") OffsetDateTime toExclusive,
			Pageable pageable);

	@Query("""
			select new banking_transaction_management_system.dto.TransactionDetailsResponse(
				tx.id,
				tx.type,
				tx.status,
				tx.amount,
				tx.currency,
				tx.sourceAccount.id,
				tx.destinationAccount.id,
				tx.description,
				tx.createdAt,
				tx.updatedAt
			)
			from BankTransaction tx
			where tx.id = :transactionId
			  and (
				(:administrator = true and (
					(tx.sourceAccount.customer is not null
						and tx.sourceAccount.accountType <> :systemType)
					or (tx.destinationAccount.customer is not null
						and tx.destinationAccount.accountType <> :systemType)
				))
				or (:administrator = false and (
					tx.sourceAccount.customer.id = :customerId
					or tx.destinationAccount.customer.id = :customerId
				))
			  )
			""")
	Optional<TransactionDetailsResponse> findDetailsVisibleToUser(
			@Param("transactionId") UUID transactionId,
			@Param("customerId") UUID customerId,
			@Param("administrator") boolean administrator,
			@Param("systemType") AccountType systemType);
}
