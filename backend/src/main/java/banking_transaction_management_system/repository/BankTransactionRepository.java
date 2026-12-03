package banking_transaction_management_system.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import banking_transaction_management_system.entity.BankTransaction;

public interface BankTransactionRepository
		extends JpaRepository<BankTransaction, UUID> {

	Optional<BankTransaction> findByInitiatedByUser_IdAndIdempotencyKey(
			UUID userId,
			String idempotencyKey);

	long countByInitiatedByUser_IdAndIdempotencyKey(UUID userId, String idempotencyKey);
}
