# Read Me First
The following was discovered as part of building this project:

* The original package name 'banking-transaction-management-system' is invalid and this project uses 'banking_transaction_management_system' instead.

# Getting Started

### PostgreSQL Configuration

The application reads its PostgreSQL connection settings from the ignored `.env` file in the repository root. Hibernate schema generation is disabled; the application does not create, update, or drop tables.

Fill in `BTMS_DB_URL`, `BTMS_DB_USERNAME`, and `BTMS_DB_PASSWORD` in `.env`. The file is ignored by Git so local connection details are not committed.

```sh
cd backend
./mvnw spring-boot:run
```

The PostgreSQL connectivity integration test runs when `BTMS_DB_URL` is set in the process environment and executes a read-only `SELECT 1`.

### Reference Documentation
For further reference, please consider the following sections:

* [Official Apache Maven documentation](https://maven.apache.org/guides/index.html)
* [Spring Boot Maven Plugin Reference Guide](https://docs.spring.io/spring-boot/4.2.0/maven-plugin)
* [Create an OCI image](https://docs.spring.io/spring-boot/4.2.0/maven-plugin/build-image.html)
* [Spring Web](https://docs.spring.io/spring-boot/4.2.0/reference/web/servlet.html)
* [Spring Boot DevTools](https://docs.spring.io/spring-boot/4.2.0/reference/using/devtools.html)
* [Validation](https://docs.spring.io/spring-boot/4.2.0/reference/io/validation.html)

### Guides
The following guides illustrate how to use some features concretely:

* [Building a RESTful Web Service](https://spring.io/guides/gs/rest-service/)
* [Serving Web Content with Spring MVC](https://spring.io/guides/gs/serving-web-content/)
* [Building REST services with Spring](https://spring.io/guides/tutorials/rest/)
* [Validation](https://spring.io/guides/gs/validating-form-input/)

### Maven Parent overrides

Due to Maven's design, elements are inherited from the parent POM to the project POM.
While most of the inheritance is fine, it also inherits unwanted elements like `<license>` and `<developers>` from the parent.
To prevent this, the project POM contains empty overrides for these elements.
If you manually switch to a different parent and actually want the inheritance, you need to remove those overrides.

