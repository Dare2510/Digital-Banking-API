package com.dare.digitalbankingapi.integration;

import com.dare.digitalbankingapi.account.dto.AccountRequest;
import com.dare.digitalbankingapi.account.entity.Currency;
import com.dare.digitalbankingapi.account.repository.AccountRepository;
import com.dare.digitalbankingapi.security.principal.AuthenticatedUser;
import com.dare.digitalbankingapi.transaction.dto.TransactionRequest;
import com.dare.digitalbankingapi.transaction.repository.TransactionRepository;
import com.dare.digitalbankingapi.transfer.dto.TransferRequest;
import com.dare.digitalbankingapi.transfer.repository.TransferRepository;
import com.dare.digitalbankingapi.user.dto.CustomerUserRequest;
import com.dare.digitalbankingapi.user.dto.UserProfileRequest;
import com.dare.digitalbankingapi.user.entity.UserRole;
import com.dare.digitalbankingapi.user.repository.UserProfileRepository;
import com.dare.digitalbankingapi.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.TestcontainersConfiguration;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public class TransferIntegrationTest {

	@Container
	@ServiceConnection
	public static PostgreSQLContainer postgreSQLContainer =
			new PostgreSQLContainer("postgres:17-alpine");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private AccountRepository accountRepository;

	@Autowired
	private TransactionRepository transactionRepository;

	@Autowired
	private TransferRepository transferRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private UserProfileRepository userProfileRepository;

	@Autowired
	private ObjectMapper objectMapper;

	//Fields

	private final String EMAIL = "testusermail@mail.com";
	private final String PASSWORD = "password";
	private final UserRole CUSTOMER_ROLE = UserRole.CUSTOMER;

	@AfterEach
	public void tearDown() {
		transactionRepository.deleteAll();
		transferRepository.deleteAll();
		accountRepository.deleteAll();
		userProfileRepository.deleteAll();
		userRepository.deleteAll();
	}

	//Tests

	@Test
	public void createTransferBetweenAccounts_whenRequestIsValid_returnsIsOK() throws Exception {
		//From User
		CustomerUserRequest loggedInUser = new CustomerUserRequest(EMAIL, PASSWORD);
		Long loggedInUserId = createUserAndGetId(loggedInUser);

		UserProfileRequest profileRequest = returnProfileRequest();
		createProfile(profileRequest, loggedInUserId);

		//To User
		CustomerUserRequest toUser = new CustomerUserRequest("toUserMail@mail.com", PASSWORD);
		Long toUserId = createUserAndGetId(toUser);

		createProfile(profileRequest, toUserId);
		//create Accounts

		AccountRequest accountRequest = new AccountRequest(Currency.EUR);
		Long fromAccountId = createAccountAndGetId(loggedInUserId, accountRequest);
		Long toAccountId = createAccountAndGetId(toUserId, accountRequest);

		depositToAccount(new TransactionRequest(fromAccountId, BigDecimal.valueOf(1000)));

		//Transfer
		TransferRequest transferRequest =
				new TransferRequest(fromAccountId, toAccountId, BigDecimal.valueOf(500),"reference");

		mockMvc.perform(post("/api/customer/transfers")
				.with(customerAuth(loggedInUserId))
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(transferRequest)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.fromAccountId").value(fromAccountId))
				.andExpect(jsonPath("$.toAccountId").value(toAccountId))
				.andExpect(jsonPath("$.transferId").exists())
				.andExpect(jsonPath("$.amount").value(500))
				.andExpect(jsonPath("$.reference").value("reference"));

	}

	@Test
	public void createTransferBetweenAccountsWhenBalanceIsInsufficient_returnsBadRequest() throws Exception {
		//From User
		CustomerUserRequest loggedInUser = new CustomerUserRequest(EMAIL, PASSWORD);
		Long loggedInUserId = createUserAndGetId(loggedInUser);

		UserProfileRequest profileRequest = returnProfileRequest();
		createProfile(profileRequest, loggedInUserId);

		//To User
		CustomerUserRequest toUser = new CustomerUserRequest("toUserMail@mail.com", PASSWORD);
		Long toUserId = createUserAndGetId(toUser);

		createProfile(profileRequest, toUserId);
		//create Accounts

		AccountRequest accountRequest = new AccountRequest(Currency.EUR);
		Long fromAccountId = createAccountAndGetId(loggedInUserId, accountRequest);
		Long toAccountId = createAccountAndGetId(toUserId, accountRequest);

		//Insufficient deposit
		depositToAccount(new TransactionRequest(fromAccountId, BigDecimal.valueOf(100)));

		TransferRequest transferRequest =
				new TransferRequest(fromAccountId, toAccountId, BigDecimal.valueOf(500),"reference");

		mockMvc.perform(post("/api/customer/transfers")
				.with(customerAuth(loggedInUserId))
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(transferRequest)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message")
						.value("Account has insufficient balance for the requested transfer"));

	}

	@Test
	public void createTransferBetweenAccountsWhenCurrencyIsDifferent_returnsBadRequest() throws Exception {
		//From User
		CustomerUserRequest loggedInUser = new CustomerUserRequest(EMAIL, PASSWORD);
		Long loggedInUserId = createUserAndGetId(loggedInUser);

		UserProfileRequest profileRequest = returnProfileRequest();
		createProfile(profileRequest, loggedInUserId);

		//To User
		CustomerUserRequest toUser = new CustomerUserRequest("toUserMail@mail.com", PASSWORD);
		Long toUserId = createUserAndGetId(toUser);

		createProfile(profileRequest, toUserId);

		//create Accounts with different currencies

		AccountRequest accountRequest = new AccountRequest(Currency.EUR);
		AccountRequest secondAccountRequest = new AccountRequest(Currency.USD);
		Long fromAccountId = createAccountAndGetId(loggedInUserId, accountRequest);
		Long toAccountId = createAccountAndGetId(toUserId, secondAccountRequest);

		depositToAccount(new TransactionRequest(fromAccountId, BigDecimal.valueOf(500)));

		TransferRequest transferRequest =
				new TransferRequest(fromAccountId, toAccountId, BigDecimal.valueOf(100),"reference");

		mockMvc.perform(post("/api/customer/transfers")
						.with(customerAuth(loggedInUserId))
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(transferRequest)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message")
						.value("Can not transfer, currencies are not equal"));

	}

	@Test
	public void viewTransferDetails_whenTransferIsFoundAndUserIsOwner_returnsDetails() throws Exception {
		//From User
		CustomerUserRequest loggedInUser = new CustomerUserRequest(EMAIL, PASSWORD);
		Long loggedInUserId = createUserAndGetId(loggedInUser);

		UserProfileRequest profileRequest = returnProfileRequest();
		createProfile(profileRequest, loggedInUserId);

		//To User
		CustomerUserRequest toUser = new CustomerUserRequest("toUserMail@mail.com", PASSWORD);
		Long toUserId = createUserAndGetId(toUser);

		createProfile(profileRequest, toUserId);

		//create Accounts

		AccountRequest accountRequest = new AccountRequest(Currency.EUR);
		Long fromAccountId = createAccountAndGetId(loggedInUserId, accountRequest);
		Long toAccountId = createAccountAndGetId(toUserId, accountRequest);

		depositToAccount(new TransactionRequest(fromAccountId, BigDecimal.valueOf(500)));

		TransferRequest transferRequest =
				new TransferRequest(fromAccountId, toAccountId, BigDecimal.valueOf(100),"reference");

		Long transferId = createTransferAndGetId(transferRequest, loggedInUserId);

		mockMvc.perform(get("/api/customer/transfers/" + transferId)
						.with(customerAuth(loggedInUserId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.fromAccountId").value(fromAccountId))
				.andExpect(jsonPath("$.toAccountId").value(toAccountId))
				.andExpect(jsonPath("$.transferId").value(transferId))
				.andExpect(jsonPath("$.amount").value(100))
				.andExpect(jsonPath("$.reference").value("reference"));
	}

	@Test
	public void viewTransferDetails_whenTransferIsFoundButUserIsNotOwner_returnsNotFound() throws Exception {

		//Logged-in user - not owner
		CustomerUserRequest loggedInUser = new CustomerUserRequest("someEmail@email.com", PASSWORD);
		Long loggedInUserId = createUserAndGetId(loggedInUser);
		//From User
		CustomerUserRequest fromUser = new CustomerUserRequest(EMAIL, PASSWORD);
		Long fromUserId = createUserAndGetId(fromUser);

		UserProfileRequest profileRequest = returnProfileRequest();
		createProfile(profileRequest, fromUserId);

		//To User
		CustomerUserRequest toUser = new CustomerUserRequest("toUserMail@mail.com", PASSWORD);
		Long toUserId = createUserAndGetId(toUser);

		createProfile(profileRequest, toUserId);

		//create Accounts

		AccountRequest accountRequest = new AccountRequest(Currency.EUR);
		Long fromAccountId = createAccountAndGetId(fromUserId, accountRequest);
		Long toAccountId = createAccountAndGetId(toUserId, accountRequest);

		depositToAccount(new TransactionRequest(fromAccountId, BigDecimal.valueOf(500)));

		TransferRequest transferRequest =
				new TransferRequest(fromAccountId, toAccountId, BigDecimal.valueOf(100),"reference");

		Long transferId = createTransferAndGetId(transferRequest, fromUserId);

		mockMvc.perform(get("/api/customer/transfers/" + transferId)
						.with(customerAuth(loggedInUserId)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message")
						.value("Transfer with id " + transferId + " not found"));
	}

	@Test
	public void viewTransferByAccountId_whenTransferAreFound_returnsListOfTransferResponses() throws Exception {

		//Logged-in User
		CustomerUserRequest loggedInUser = new CustomerUserRequest(EMAIL, PASSWORD);
		Long loggedInUserId = createUserAndGetId(loggedInUser);

		UserProfileRequest profileRequest = returnProfileRequest();
		createProfile(profileRequest, loggedInUserId);

		//To User
		CustomerUserRequest toUser = new CustomerUserRequest("toUserMail@mail.com", PASSWORD);
		Long toUserId = createUserAndGetId(toUser);

		createProfile(profileRequest, toUserId);

		//create Accounts

		AccountRequest accountRequest = new AccountRequest(Currency.EUR);
		Long fromAccountId = createAccountAndGetId(loggedInUserId, accountRequest);
		Long toAccountId = createAccountAndGetId(toUserId, accountRequest);

		depositToAccount(new TransactionRequest(fromAccountId, BigDecimal.valueOf(1000)));

		TransferRequest firstTransferRequest =
				new TransferRequest(fromAccountId, toAccountId, BigDecimal.valueOf(100), "firstReference");
		TransferRequest secondTransferRequest =
				new TransferRequest(fromAccountId, toAccountId, BigDecimal.valueOf(200), "secondReference");
		TransferRequest thirdTransferRequest =
				new TransferRequest(fromAccountId, toAccountId, BigDecimal.valueOf(300), "thirdReference");
		TransferRequest fourthTransferRequest =
				new TransferRequest(fromAccountId, toAccountId, BigDecimal.valueOf(400), "fourthReference");

		Long firstTransferId = createTransferAndGetId(firstTransferRequest, loggedInUserId);
		Long secondTransferId = createTransferAndGetId(secondTransferRequest, loggedInUserId);
		Long thirdTransferId = createTransferAndGetId(thirdTransferRequest, loggedInUserId);
		Long fourthTransferId = createTransferAndGetId(fourthTransferRequest, loggedInUserId);

		mockMvc.perform(get("/api/customer/transfers/all/" + fromAccountId)
						.with(customerAuth(loggedInUserId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].fromAccountId", everyItem(is(fromAccountId.intValue()))))
				.andExpect(jsonPath("$[*].toAccountId", everyItem(is(toAccountId.intValue()))))
				.andExpect(jsonPath("$.[0].transferId").value(fourthTransferId))
				.andExpect(jsonPath("$.[1].transferId").value(thirdTransferId))
				.andExpect(jsonPath("$.[2].transferId").value(secondTransferId))
				.andExpect(jsonPath("$.[3].transferId").value(firstTransferId))
				.andExpect(jsonPath("$.[0].amount").value(fourthTransferRequest.getAmount().doubleValue()))
				.andExpect(jsonPath("$.[1].amount").value(thirdTransferRequest.getAmount().doubleValue()))
				.andExpect(jsonPath("$.[2].amount").value(secondTransferRequest.getAmount().doubleValue()))
				.andExpect(jsonPath("$.[3].amount").value(firstTransferRequest.getAmount().doubleValue()))
				.andExpect(jsonPath("$.[0].reference").value(fourthTransferRequest.getReference()))
				.andExpect(jsonPath("$.[1].reference").value(thirdTransferRequest.getReference()))
				.andExpect(jsonPath("$.[2].reference").value(secondTransferRequest.getReference()))
				.andExpect(jsonPath("$.[3].reference").value(firstTransferRequest.getReference()));


	}

	@Test
	public void viewTransferByAccountId_whenNoTransferAreFound_returnsEmptyListOfTransferResponses() throws Exception {

		//Logged-in User
		CustomerUserRequest loggedInUser = new CustomerUserRequest(EMAIL, PASSWORD);
		Long loggedInUserId = createUserAndGetId(loggedInUser);

		UserProfileRequest profileRequest = returnProfileRequest();
		createProfile(profileRequest, loggedInUserId);

		AccountRequest accountRequest = new AccountRequest(Currency.EUR);
		Long fromAccountId = createAccountAndGetId(loggedInUserId, accountRequest);

		//No Transfers - empty List

		mockMvc.perform(get("/api/customer/transfers/all/" + fromAccountId)
						.with(customerAuth(loggedInUserId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size()").value(0))
				.andExpect(jsonPath("$[0]").doesNotExist());

	}

	@Test
	public void getPageOfTransfers_withPageableDefault_returnsIsOK() throws Exception {
		mockMvc.perform(get("/api/staff/transfers")
						.with(adminAuth())
						.param("page", "0")
						.param("size", "20")
						.param("sort", "createdAt")
						.param("direction", "ASC"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isArray())
				.andExpect(jsonPath("$.size").value(20));
	}

		//Helper

	private UserProfileRequest returnProfileRequest() {
		return new UserProfileRequest(
				"Name",
				"Surname",
				"Street",
				"5",
				"City",
				"123456",
				"Country"
		);
	}

	private RequestPostProcessor customerAuth(Long userId) {
		AuthenticatedUser customer = new AuthenticatedUser(
				userId, EMAIL, CUSTOMER_ROLE
		);

		UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
				customer,
				null,
				List.of(new SimpleGrantedAuthority("ROLE_" + CUSTOMER_ROLE.name())));

		return authentication(auth);
	}

	private RequestPostProcessor adminAuth() {
		//99 -> random admin id
		AuthenticatedUser admin = new AuthenticatedUser(
				99L, "adminMail@mail.com", UserRole.ADMIN
		);

		UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
				admin,
				null,
				List.of(new SimpleGrantedAuthority("ROLE_" + UserRole.ADMIN.name())));

		return authentication(auth);
	}

	private Long createUserAndGetId(CustomerUserRequest customerUserRequest) throws Exception {
		String response = mockMvc.perform(post("/api/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(customerUserRequest)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		return ((Number) JsonPath.read(response, "$.id")).longValue();

	}

	private void createProfile(UserProfileRequest profileRequest, Long userId) throws Exception {
		mockMvc.perform(post("/api/auth/register/profile")
						.with(customerAuth(userId))
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(profileRequest)))
				.andExpect(status().isOk());
	}

	private Long createAccountAndGetId(Long userId, AccountRequest accountRequest) throws Exception {
		String response = mockMvc.perform(post("/api/customer/accounts")
						.with(customerAuth(userId))
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(accountRequest)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		return ((Number) JsonPath.read(response, "$.id")).longValue();
	}

	private void depositToAccount(TransactionRequest transactionRequest) throws Exception {
		mockMvc.perform(post("/api/staff/accounts/deposits")
						.with(adminAuth())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(transactionRequest)))
				.andExpect(status().isOk());
	}

	private Long createTransferAndGetId(TransferRequest transferRequest, Long userId) throws Exception {

		String response = mockMvc.perform(post("/api/customer/transfers")
						.with(customerAuth(userId))
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(transferRequest)))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

		return ((Number) JsonPath.read(response, "$.transferId")).longValue();
	}
}
