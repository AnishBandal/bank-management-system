package banking_transaction_management_system.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@EnabledIfEnvironmentVariable(named = "BTMS_DB_URL", matches = "jdbc:postgresql:.+")
class PostgresConnectionTest {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void canExecuteQueryAgainstPostgres() {
		Integer result = jdbcTemplate.queryForObject("SELECT 1", Integer.class);

		assertEquals(1, result);
	}
}
