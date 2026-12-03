package banking_transaction_management_system.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "roles")
public class Role {

	@Id
	@Column(name = "code", nullable = false, length = 30)
	private String code;

	@Column(name = "description", nullable = false, length = 200)
	private String description;

	protected Role() {
	}

	public String getCode() {
		return code;
	}

	public String getDescription() {
		return description;
	}
}
