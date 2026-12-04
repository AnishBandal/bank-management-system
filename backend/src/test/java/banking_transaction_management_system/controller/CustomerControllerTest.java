package banking_transaction_management_system.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import banking_transaction_management_system.dto.CreateCustomerRequest;
import banking_transaction_management_system.dto.CustomerResponse;
import banking_transaction_management_system.dto.UpdateCustomerRequest;
import banking_transaction_management_system.entity.CustomerStatus;
import banking_transaction_management_system.exception.CustomerNotFoundException;
import banking_transaction_management_system.exception.DuplicateCustomerEmailException;
import banking_transaction_management_system.repository.AppUserRepository;
import banking_transaction_management_system.security.ActiveUserJwtAuthenticationConverter;
import banking_transaction_management_system.security.JwtConfiguration;
import banking_transaction_management_system.security.SecurityConfiguration;
import banking_transaction_management_system.service.AuditService;
import banking_transaction_management_system.service.CustomerService;

@WebMvcTest(CustomerController.class)
@WithMockUser(username = "ff3f65f3-9377-4e8f-a189-37cf318c96a0", roles = "ADMIN")
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import({SecurityConfiguration.class, JwtConfiguration.class,
		ActiveUserJwtAuthenticationConverter.class})
class CustomerControllerTest {

	private static final UUID ADMIN_USER_ID =
			UUID.fromString("ff3f65f3-9377-4e8f-a189-37cf318c96a0");
	private static final UUID CUSTOMER_ID = UUID.fromString("aa3f65f3-9377-4e8f-a189-37cf318c96a0");
	private static final String CUSTOMER_JSON = """
			{
			  "firstName": "Ada",
			  "lastName": "Lovelace",
			  "email": "ada@example.test",
			  "phoneNumber": "+14155552671",
			  "dateOfBirth": "1990-12-10",
			  "addressLine1": "1 Analytical Engine Way",
			  "addressLine2": null,
			  "city": "London",
			  "stateRegion": null,
			  "postalCode": "N1",
			  "countryCode": "GB"
			}
			""";

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private CustomerService customerService;

	@MockitoBean
	private AppUserRepository appUserRepository;

	@MockitoBean
	private AuditService auditService;

	@Test
	void createCustomerReturnsCreatedResponseAndLocation() throws Exception {
		when(customerService.createCustomer(eq(ADMIN_USER_ID), any(CreateCustomerRequest.class)))
				.thenReturn(customerResponse());

		mockMvc.perform(post("/api/customers")
						.contentType("application/json")
						.content(CUSTOMER_JSON))
				.andExpect(status().isCreated())
				.andExpect(header().string("Location", "/api/customers/" + CUSTOMER_ID))
				.andExpect(jsonPath("$.id").value(CUSTOMER_ID.toString()))
				.andExpect(jsonPath("$.status").value("ACTIVE"));

		verify(customerService).createCustomer(
				eq(ADMIN_USER_ID), any(CreateCustomerRequest.class));
	}

	@Test
	void listCustomersReturnsPagedResponse() throws Exception {
		Page<CustomerResponse> page = new PageImpl<>(
				List.of(customerResponse()), PageRequest.of(0, 20), 1);
		when(customerService.getCustomers(0, 20)).thenReturn(page);

		mockMvc.perform(get("/api/customers"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].id").value(CUSTOMER_ID.toString()))
				.andExpect(jsonPath("$.totalElements").value(1));
	}

	@Test
	void getCustomerReturnsCustomerById() throws Exception {
		when(customerService.getCustomer(CUSTOMER_ID)).thenReturn(customerResponse());

		mockMvc.perform(get("/api/customers/{id}", CUSTOMER_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.email").value("ada@example.test"));

		verify(customerService).getCustomer(CUSTOMER_ID);
	}

	@Test
	void updateCustomerReturnsUpdatedDetails() throws Exception {
		when(customerService.updateCustomer(
				eq(ADMIN_USER_ID), eq(CUSTOMER_ID), any(UpdateCustomerRequest.class)))
				.thenReturn(customerResponse());

		mockMvc.perform(put("/api/customers/{id}", CUSTOMER_ID)
						.contentType("application/json")
						.content(CUSTOMER_JSON))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.firstName").value("Ada"));
	}

	@Test
	void updateCustomerStatusReturnsUpdatedStatus() throws Exception {
		CustomerResponse suspended = new CustomerResponse(
				CUSTOMER_ID, "Ada", "Lovelace", "ada@example.test", "+14155552671",
				LocalDate.of(1990, 12, 10), "1 Analytical Engine Way", null, "London",
				null, "N1", "GB", CustomerStatus.SUSPENDED, timestamp(), timestamp());
		when(customerService.updateCustomerStatus(
				ADMIN_USER_ID, CUSTOMER_ID, CustomerStatus.SUSPENDED))
				.thenReturn(suspended);

		mockMvc.perform(patch("/api/customers/{id}/status", CUSTOMER_ID)
						.contentType("application/json")
						.content("{\"status\":\"SUSPENDED\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("SUSPENDED"));
	}

	@Test
	void customerNotFoundReturns404() throws Exception {
		when(customerService.getCustomer(CUSTOMER_ID))
				.thenThrow(new CustomerNotFoundException(CUSTOMER_ID));

		mockMvc.perform(get("/api/customers/{id}", CUSTOMER_ID))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(
						"Customer with id " + CUSTOMER_ID + " was not found."));
	}

	@Test
	void duplicateEmailReturnsConflict() throws Exception {
		when(customerService.createCustomer(eq(ADMIN_USER_ID), any(CreateCustomerRequest.class)))
				.thenThrow(new DuplicateCustomerEmailException());

		mockMvc.perform(post("/api/customers")
						.contentType("application/json")
						.content(CUSTOMER_JSON))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message")
						.value("A customer with this email already exists."));
	}

	@Test
	void invalidCustomerRequestReturnsValidationErrors() throws Exception {
		mockMvc.perform(post("/api/customers")
						.contentType("application/json")
						.content("""
								{
								  "firstName": "",
								  "lastName": "",
								  "email": "not-an-email",
								  "phoneNumber": "123",
								  "dateOfBirth": "1815-12-10"
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("Request validation failed."))
				.andExpect(jsonPath("$.errors.firstName").exists())
				.andExpect(jsonPath("$.errors.email").exists())
				.andExpect(jsonPath("$.errors.phoneNumber").exists());

		verifyNoInteractions(customerService);
	}

	@Test
	@WithMockUser(roles = "CUSTOMER")
	void customerRoleCannotAccessCustomerAdministrationEndpoints() throws Exception {
		mockMvc.perform(get("/api/customers"))
				.andExpect(status().isForbidden());

		verifyNoInteractions(customerService);
	}

	private CustomerResponse customerResponse() {
		return new CustomerResponse(
				CUSTOMER_ID, "Ada", "Lovelace", "ada@example.test", "+14155552671",
				LocalDate.of(1990, 12, 10), "1 Analytical Engine Way", null, "London",
				null, "N1", "GB", CustomerStatus.ACTIVE, timestamp(), timestamp());
	}

	private static OffsetDateTime timestamp() {
		return OffsetDateTime.of(2025, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
	}
}
