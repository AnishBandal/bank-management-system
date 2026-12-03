package banking_transaction_management_system.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import banking_transaction_management_system.entity.Role;

public interface RoleRepository extends JpaRepository<Role, String> {
}
