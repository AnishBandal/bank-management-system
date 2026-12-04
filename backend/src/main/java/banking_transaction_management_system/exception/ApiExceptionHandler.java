package banking_transaction_management_system.exception;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import banking_transaction_management_system.dto.ApiErrorResponse;
import banking_transaction_management_system.service.AuditService;

@RestControllerAdvice
public class ApiExceptionHandler {

	private final AuditService auditService;

	public ApiExceptionHandler(AuditService auditService) {
		this.auditService = auditService;
	}

	@ExceptionHandler(AccountNotFoundException.class)
	public ResponseEntity<ApiErrorResponse> handleAccountNotFound(
			AccountNotFoundException exception) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(CustomerNotActiveException.class)
	public ResponseEntity<ApiErrorResponse> handleCustomerNotActive(
			CustomerNotActiveException exception) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(InvalidAccountRequestException.class)
	public ResponseEntity<ApiErrorResponse> handleInvalidAccountRequest(
			InvalidAccountRequestException exception) {
		return ResponseEntity.badRequest()
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(InvalidAccountStateException.class)
	public ResponseEntity<ApiErrorResponse> handleInvalidAccountState(
			InvalidAccountStateException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(AccountNumberAllocationException.class)
	public ResponseEntity<ApiErrorResponse> handleAccountNumberAllocation(
			AccountNumberAllocationException exception) {
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(AccessDeniedException.class)
	public ResponseEntity<ApiErrorResponse> handleAccessDenied(
			AccessDeniedException exception,
			HttpServletRequest request) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		boolean authenticated = authentication != null
				&& authentication.isAuthenticated()
				&& !(authentication instanceof AnonymousAuthenticationToken);
		String actorSubject = authenticated ? authentication.getName() : null;
		auditService.recordSecurityAccessAttempt(
				actorSubject, authenticated, request.getMethod());
		return ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(InvalidAuditLogRequestException.class)
	public ResponseEntity<ApiErrorResponse> handleInvalidAuditLogRequest(
			InvalidAuditLogRequestException exception) {
		return ResponseEntity.badRequest()
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ApiErrorResponse> handleDataIntegrityViolation(
			DataIntegrityViolationException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiErrorResponse(
						"The request conflicts with existing data.", Map.of()));
	}

	@ExceptionHandler(IdempotencyKeyReuseException.class)
	public ResponseEntity<ApiErrorResponse> handleIdempotencyKeyReuse(
			IdempotencyKeyReuseException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(InvalidTransactionRequestException.class)
	public ResponseEntity<ApiErrorResponse> handleInvalidTransactionRequest(
			InvalidTransactionRequestException exception) {
		return ResponseEntity.badRequest()
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(InvalidTransactionStateException.class)
	public ResponseEntity<ApiErrorResponse> handleInvalidTransactionState(
			InvalidTransactionStateException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(TransactionNotFoundException.class)
	public ResponseEntity<ApiErrorResponse> handleTransactionNotFound(
			TransactionNotFoundException exception) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(SystemAccountUnavailableException.class)
	public ResponseEntity<ApiErrorResponse> handleSystemAccountUnavailable(
			SystemAccountUnavailableException exception) {
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(CustomerNotFoundException.class)
	public ResponseEntity<ApiErrorResponse> handleNotFound(CustomerNotFoundException exception) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(AuthenticationFailedException.class)
	public ResponseEntity<ApiErrorResponse> handleAuthenticationFailed(
			AuthenticationFailedException exception) {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(UsernameAlreadyExistsException.class)
	public ResponseEntity<ApiErrorResponse> handleUsernameAlreadyExists(
			UsernameAlreadyExistsException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(CustomerAlreadyRegisteredException.class)
	public ResponseEntity<ApiErrorResponse> handleCustomerAlreadyRegistered(
			CustomerAlreadyRegisteredException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(CustomerNotEligibleException.class)
	public ResponseEntity<ApiErrorResponse> handleCustomerNotEligible(
			CustomerNotEligibleException exception) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(InvalidRegistrationRequestException.class)
	public ResponseEntity<ApiErrorResponse> handleInvalidRegistrationRequest(
			InvalidRegistrationRequestException exception) {
		return ResponseEntity.badRequest()
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(DuplicateCustomerEmailException.class)
	public ResponseEntity<ApiErrorResponse> handleDuplicateEmail(
			DuplicateCustomerEmailException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(InvalidCustomerRequestException.class)
	public ResponseEntity<ApiErrorResponse> handleInvalidRequest(
			InvalidCustomerRequestException exception) {
		return ResponseEntity.badRequest()
				.body(new ApiErrorResponse(exception.getMessage(), Map.of()));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ApiErrorResponse> handleValidation(
			MethodArgumentNotValidException exception) {
		Map<String, String> errors = new LinkedHashMap<>();
		exception.getBindingResult().getFieldErrors().forEach(error ->
				errors.putIfAbsent(error.getField(),
						Objects.requireNonNullElse(error.getDefaultMessage(), "Invalid value.")));

		return ResponseEntity.badRequest()
				.body(new ApiErrorResponse("Request validation failed.", errors));
	}

	@ExceptionHandler({
			HttpMessageNotReadableException.class,
			MethodArgumentTypeMismatchException.class
	})
	public ResponseEntity<ApiErrorResponse> handleUnreadableRequest(Exception exception) {
		return ResponseEntity.badRequest()
				.body(new ApiErrorResponse("Request contains an invalid value.", Map.of()));
	}
}
