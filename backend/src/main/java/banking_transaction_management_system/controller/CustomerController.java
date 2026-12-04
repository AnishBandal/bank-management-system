package banking_transaction_management_system.controller;

import java.net.URI;
import java.security.Principal;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import banking_transaction_management_system.dto.CreateCustomerRequest;
import banking_transaction_management_system.dto.CustomerPageResponse;
import banking_transaction_management_system.dto.CustomerResponse;
import banking_transaction_management_system.dto.UpdateCustomerRequest;
import banking_transaction_management_system.dto.UpdateCustomerStatusRequest;
import banking_transaction_management_system.service.CustomerService;

@RestController
@RequestMapping("/api/customers")
public class CustomerController {

	private final CustomerService customerService;

	public CustomerController(CustomerService customerService) {
		this.customerService = customerService;
	}

	@PostMapping
	public ResponseEntity<CustomerResponse> createCustomer(
			Principal principal,
			@Valid @RequestBody CreateCustomerRequest request) {
		CustomerResponse customer = customerService.createCustomer(userId(principal), request);
		return ResponseEntity.created(URI.create("/api/customers/" + customer.id()))
				.body(customer);
	}

	@GetMapping
	public CustomerPageResponse getCustomers(
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		var customers = customerService.getCustomers(page, size);
		return new CustomerPageResponse(
				customers.getContent(),
				customers.getNumber(),
				customers.getSize(),
				customers.getTotalElements(),
				customers.getTotalPages());
	}

	@GetMapping("/{id}")
	public CustomerResponse getCustomer(@PathVariable UUID id) {
		return customerService.getCustomer(id);
	}

	@PutMapping("/{id}")
	public CustomerResponse updateCustomer(
			Principal principal,
			@PathVariable UUID id,
			@Valid @RequestBody UpdateCustomerRequest request) {
		return customerService.updateCustomer(userId(principal), id, request);
	}

	@PatchMapping("/{id}/status")
	public CustomerResponse updateCustomerStatus(
			Principal principal,
			@PathVariable UUID id,
			@Valid @RequestBody UpdateCustomerStatusRequest request) {
		return customerService.updateCustomerStatus(userId(principal), id, request.status());
	}

	private UUID userId(Principal principal) {
		return UUID.fromString(principal.getName());
	}
}
