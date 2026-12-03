package banking_transaction_management_system.repository;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import banking_transaction_management_system.entity.AppUser;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

	boolean existsByUsernameIgnoreCase(String username);

	boolean existsByCustomer_Id(UUID customerId);

	@EntityGraph(attributePaths = {"roles", "customer"})
	Optional<AppUser> findWithRolesAndCustomerById(UUID id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select user from AppUser user where lower(user.username) = lower(:username)")
	Optional<AppUser> findByUsernameForUpdate(@Param("username") String username);
}
