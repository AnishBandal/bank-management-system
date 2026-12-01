package banking_transaction_management_system.dto;

import java.util.Map;

public record ApiErrorResponse(String message, Map<String, String> errors) {
}
