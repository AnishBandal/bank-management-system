package banking_transaction_management_system.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import banking_transaction_management_system.entity.Account;
import banking_transaction_management_system.entity.AccountStatus;
import banking_transaction_management_system.entity.AccountType;

public interface AccountRepository extends JpaRepository<Account, UUID> {

	boolean existsByAccountNumber(String accountNumber);

	@Query("""
			select account.id
			from Account account
			where account.accountType = :accountType
			  and account.currency = :currency
			order by account.id
			""")
	List<UUID> findSystemAccountIdsByCurrency(
			@Param("accountType") AccountType accountType,
			@Param("currency") String currency,
			Pageable pageable);

	@Query("""
			select account
			from Account account
			where account.customer is not null
			  and account.accountType <> :systemType
			  and (:customerId is null or account.customer.id = :customerId)
			  and (:accountType is null or account.accountType = :accountType)
			  and (:status is null or account.status = :status)
			""")
	Page<Account> findCustomerAccounts(
			@Param("customerId") UUID customerId,
			@Param("accountType") AccountType accountType,
			@Param("status") AccountStatus status,
			@Param("systemType") AccountType systemType,
			Pageable pageable);

	@Query("""
			select account
			from Account account
			where account.id = :accountId
			  and account.customer is not null
			  and account.accountType <> :systemType
			""")
	Optional<Account> findCustomerAccountById(
			@Param("accountId") UUID accountId,
			@Param("systemType") AccountType systemType);

	@Query("""
			select account
			from Account account
			where account.id = :accountId
			  and account.customer.id = :customerId
			  and account.customer is not null
			  and account.accountType <> :systemType
			""")
	Optional<Account> findCustomerAccountByIdAndCustomerId(
			@Param("accountId") UUID accountId,
			@Param("customerId") UUID customerId,
			@Param("systemType") AccountType systemType);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
			select account
			from Account account
			where account.id = :accountId
			  and account.customer is not null
			  and account.accountType <> :systemType
			""")
	Optional<Account> findCustomerAccountByIdForUpdate(
			@Param("accountId") UUID accountId,
			@Param("systemType") AccountType systemType);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select account from Account account where account.id = :accountId")
	Optional<Account> findAccountByIdForUpdate(@Param("accountId") UUID accountId);
}
