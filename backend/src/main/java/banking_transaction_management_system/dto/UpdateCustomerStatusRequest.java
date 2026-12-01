package banking_transaction_management_system.dto;

import banking_transaction_management_system.entity.CustomerStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateCustomerStatusRequest(@NotNull CustomerStatus status) {
}
