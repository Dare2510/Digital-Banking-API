package com.dare.digitalbankingapi.integration;

import com.dare.digitalbankingapi.user.dto.CustomerUserRequest;
import com.dare.digitalbankingapi.user.exceptions.EmailNotAvailableException;
import com.dare.digitalbankingapi.user.repository.UserProfileRepository;
import com.dare.digitalbankingapi.user.repository.UserRepository;
import com.dare.digitalbankingapi.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.TestcontainersConfiguration;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public class UserConcurrencyTest {

	@Container
	@ServiceConnection
	public static PostgreSQLContainer postgreSQLContainer =
			new PostgreSQLContainer("postgres:17-alpine");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private UserProfileRepository userProfileRepository;

	@Autowired
	private UserService  userService;

	@Autowired
	private ObjectMapper objectMapper;

	//Fields

	private final String EMAIL = "testusermail@mail.com";
	private final String PASSWORD = "password";

	private final String UPDATED_EMAIL = "updatedtestusermail.com";


	@AfterEach
	public void tearDown() {
		userRepository.findByEmail(EMAIL)
				.ifPresent(user -> {
					userRepository.delete(user);
				});

		userRepository.findByEmail(UPDATED_EMAIL)
				.ifPresent(user -> {
					userRepository.delete(user);
				});
	}

	@Test
	public void concurrentUserCreation_whenEmailsAreTheSame_throwsEmailNotAvailableException() throws Exception {
		CustomerUserRequest request = new CustomerUserRequest(EMAIL, PASSWORD);

		ExecutorService executorService = Executors.newFixedThreadPool(2);

		CountDownLatch ready = new CountDownLatch(2);

		CountDownLatch start = new CountDownLatch(1);

		Callable<Boolean> task = () -> {
			try {
				ready.countDown();

				start.await();

				userService.createCostumerUser(request);

				return true;
			} catch (EmailNotAvailableException e) {

				return false;
			}
		};

		try {
			Future<Boolean> registerA = executorService.submit(task);
			Future<Boolean> registerB = executorService.submit(task);

			ready.await();
			start.countDown();

			boolean successA = registerA.get();
			boolean successB = registerB.get();

			long successSum =
					Stream.of(successA, successB)
							.filter(Boolean::booleanValue)
							.count();
			assertEquals(1, successSum);
			assertEquals(1, userRepository.countByEmail(EMAIL));

		} finally {
			executorService.shutdown();
		}

	}
}
