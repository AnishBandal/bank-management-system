package banking_transaction_management_system.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import banking_transaction_management_system.entity.Customer;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

	@Query(value = "SELECT EXISTS (SELECT 1 FROM customers WHERE lower(email) = lower(:email))",
			nativeQuery = true)
	boolean existsEmailIgnoreCase(@Param("email") String email);

	@Query(value = """
			SELECT EXISTS (
				SELECT 1
				FROM customers
				WHERE lower(email) = lower(:email)
				  AND id <> :customerId
			)
			""", nativeQuery = true)
	boolean existsEmailIgnoreCaseForAnotherCustomer(
			@Param("email") String email,
			@Param("customerId") UUID customerId);
}
