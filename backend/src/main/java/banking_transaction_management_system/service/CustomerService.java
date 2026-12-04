package banking_transaction_management_system.service;

import java.util.Map;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import banking_transaction_management_system.dto.CreateCustomerRequest;
import banking_transaction_management_system.dto.CustomerResponse;
import banking_transaction_management_system.dto.UpdateCustomerRequest;
import banking_transaction_management_system.entity.AuditEntityType;
import banking_transaction_management_system.entity.AuditEventType;
import banking_transaction_management_system.entity.AuditOutcome;
import banking_transaction_management_system.entity.Customer;
import banking_transaction_management_system.entity.CustomerStatus;
import banking_transaction_management_system.exception.CustomerNotFoundException;
import banking_transaction_management_system.exception.DuplicateCustomerEmailException;
import banking_transaction_management_system.exception.InvalidCustomerRequestException;
import banking_transaction_management_system.repository.CustomerRepository;

@Service
public class CustomerService {

	private static final int MAX_PAGE_SIZE = 100;
	private static final String EMAIL_UNIQUE_INDEX = "uq_customers_email_lower";

	private final CustomerRepository customerRepository;
	private final AuditService auditService;

	public CustomerService(CustomerRepository customerRepository, AuditService auditService) {
		this.customerRepository = customerRepository;
		this.auditService = auditService;
	}

	@Transactional
	public CustomerResponse createCustomer(CreateCustomerRequest request) {
		return createCustomer(null, request);
	}

	@Transactional
	public CustomerResponse createCustomer(
			UUID actorUserId,
			CreateCustomerRequest request) {
		String email = request.email().trim();
		if (customerRepository.existsEmailIgnoreCase(email)) {
			throw new DuplicateCustomerEmailException();
		}

		Customer customer = new Customer(
				request.firstName().trim(),
				request.lastName().trim(),
				email,
				normalizePhoneNumber(request.phoneNumber()),
				request.dateOfBirth(),
				request.addressLine1(),
				request.addressLine2(),
				request.city(),
				request.stateRegion(),
				request.postalCode(),
				request.countryCode());
		CustomerResponse response = saveCustomer(customer);
		auditService.record(
				actorUserId,
				AuditEventType.CUSTOMER_CREATED,
				AuditEntityType.CUSTOMER,
				customer.getId(),
				AuditOutcome.SUCCESS,
				null,
				Map.of("status", customer.getStatus().name()));
		return response;
	}

	@Transactional(readOnly = true)
	public Page<CustomerResponse> getCustomers(int page, int size) {
		if (page < 0) {
			throw new InvalidCustomerRequestException("Page must be zero or greater.");
		}
		if (size < 1 || size > MAX_PAGE_SIZE) {
			throw new InvalidCustomerRequestException(
					"Page size must be between 1 and " + MAX_PAGE_SIZE + ".");
		}

		PageRequest pageRequest = PageRequest.of(page, size, Sort.by("createdAt").descending());
		return customerRepository.findAll(pageRequest).map(this::toResponse);
	}

	@Transactional(readOnly = true)
	public CustomerResponse getCustomer(UUID customerId) {
		return toResponse(findCustomer(customerId));
	}

	@Transactional
	public CustomerResponse updateCustomer(UUID customerId, UpdateCustomerRequest request) {
		return updateCustomer(null, customerId, request);
	}

	@Transactional
	public CustomerResponse updateCustomer(
			UUID actorUserId,
			UUID customerId,
			UpdateCustomerRequest request) {
		Customer customer = findCustomer(customerId);
		String email = request.email().trim();
		if (customerRepository.existsEmailIgnoreCaseForAnotherCustomer(email, customerId)) {
			throw new DuplicateCustomerEmailException();
		}

		customer.updateDetails(
				request.firstName().trim(),
				request.lastName().trim(),
				email,
				normalizePhoneNumber(request.phoneNumber()),
				request.dateOfBirth(),
				request.addressLine1(),
				request.addressLine2(),
				request.city(),
				request.stateRegion(),
				request.postalCode(),
				request.countryCode());
		CustomerResponse response = saveCustomer(customer);
		auditService.record(
				actorUserId,
				AuditEventType.CUSTOMER_UPDATED,
				AuditEntityType.CUSTOMER,
				customer.getId(),
				AuditOutcome.SUCCESS,
				null,
				Map.of());
		return response;
	}

	@Transactional
	public CustomerResponse updateCustomerStatus(UUID customerId, CustomerStatus status) {
		return updateCustomerStatus(null, customerId, status);
	}

	@Transactional
	public CustomerResponse updateCustomerStatus(
			UUID actorUserId,
			UUID customerId,
			CustomerStatus status) {
		Customer customer = findCustomer(customerId);
		CustomerStatus previousStatus = customer.getStatus();
		customer.updateStatus(status);
		CustomerResponse response = saveCustomer(customer);
		if (previousStatus != customer.getStatus()) {
			auditService.record(
					actorUserId,
					AuditEventType.CUSTOMER_STATUS_CHANGED,
					AuditEntityType.CUSTOMER,
					customer.getId(),
					AuditOutcome.SUCCESS,
					null,
					Map.of(
							"fromStatus", previousStatus.name(),
							"toStatus", customer.getStatus().name()));
		}
		return response;
	}

	private Customer findCustomer(UUID customerId) {
		return customerRepository.findById(customerId)
				.orElseThrow(() -> new CustomerNotFoundException(customerId));
	}

	private CustomerResponse saveCustomer(Customer customer) {
		try {
			return toResponse(customerRepository.saveAndFlush(customer));
		} catch (DataIntegrityViolationException exception) {
			if (isEmailUniqueViolation(exception)) {
				throw new DuplicateCustomerEmailException();
			}
			throw exception;
		}
	}

	private boolean isEmailUniqueViolation(Throwable exception) {
		Throwable cause = exception;
		while (cause != null) {
			if (cause instanceof ConstraintViolationException violation) {
				return EMAIL_UNIQUE_INDEX.equals(violation.getConstraintName());
			}
			cause = cause.getCause();
		}
		return false;
	}

	private CustomerResponse toResponse(Customer customer) {
		return new CustomerResponse(
				customer.getId(),
				customer.getFirstName(),
				customer.getLastName(),
				customer.getEmail(),
				customer.getPhoneNumber(),
				customer.getDateOfBirth(),
				customer.getAddressLine1(),
				customer.getAddressLine2(),
				customer.getCity(),
				customer.getStateRegion(),
				customer.getPostalCode(),
				customer.getCountryCode(),
				customer.getStatus(),
				customer.getCreatedAt(),
				customer.getUpdatedAt());
	}

	private String normalizePhoneNumber(String phoneNumber) {
		String normalizedPhoneNumber = phoneNumber.replaceAll("[\\s().-]", "");
		if (!normalizedPhoneNumber.matches("\\+[1-9][0-9]{7,14}")) {
			throw new InvalidCustomerRequestException(
					"Phone number must be a valid international E.164 number.");
		}
		return normalizedPhoneNumber;
	}
}
