package banking_transaction_management_system.dto;

import java.util.Set;
import java.util.UUID;

public record AuthenticatedUserResponse(UUID id, UUID customerId, String username, Set<String> roles) {
}
