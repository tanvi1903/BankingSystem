package com.banking.bankingsystem;

import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class EnterpriseSecurityAndWorkflowTest {

    @Autowired private WebApplicationContext context;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        if (!customerRepository.existsById("CUST-SEC-ADM")) {
            customerRepository.save(Customer.builder()
                    .customerId("CUST-SEC-ADM")
                    .fullName("Sec Admin")
                    .email("secadmin@bank.test")
                    .phone("9111111111")
                    .passwordHash(passwordEncoder.encode("Admin@123"))
                    .role(UserRole.ADMIN)
                    .status(CustomerStatus.ACTIVE)
                    .kycStatus("VERIFIED")
                    .build());
        }

        Customer c1 = customerRepository.findById("CUST-SEC-1").orElseGet(() ->
                customerRepository.save(Customer.builder()
                        .customerId("CUST-SEC-1")
                        .fullName("Customer One")
                        .email("custone@bank.test")
                        .phone("9222222221")
                        .passwordHash(passwordEncoder.encode("Pass@123"))
                        .role(UserRole.CUSTOMER)
                        .status(CustomerStatus.ACTIVE)
                        .kycStatus("VERIFIED")
                        .build()));

        Customer c2 = customerRepository.findById("CUST-SEC-2").orElseGet(() ->
                customerRepository.save(Customer.builder()
                        .customerId("CUST-SEC-2")
                        .fullName("Customer Two")
                        .email("custtwo@bank.test")
                        .phone("9222222222")
                        .passwordHash(passwordEncoder.encode("Pass@123"))
                        .role(UserRole.CUSTOMER)
                        .status(CustomerStatus.ACTIVE)
                        .kycStatus("VERIFIED")
                        .build()));

        if (!accountRepository.existsById("ACC-SEC-1")) {
            accountRepository.save(Account.builder()
                    .accountId("ACC-SEC-1")
                    .customer(c1)
                    .accountType(AccountType.SAVINGS)
                    .balance(new BigDecimal("10000.00"))
                    .status(AccountStatus.ACTIVE)
                    .build());
        }
        if (!accountRepository.existsById("ACC-SEC-2")) {
            accountRepository.save(Account.builder()
                    .accountId("ACC-SEC-2")
                    .customer(c2)
                    .accountType(AccountType.SAVINGS)
                    .balance(new BigDecimal("25000.00"))
                    .status(AccountStatus.ACTIVE)
                    .build());
        }
    }

    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        Map<String, Object> body = objectMapper.readValue(res.getResponse().getContentAsString(), new TypeReference<>() {});
        return (String) body.get("token");
    }

    @Test
    void testCustomerIsolationAndRbacEnforcement() throws Exception {
        String c1Token = loginAndGetToken("custone@bank.test", "Pass@123");

        // Customer 1 sees ONLY ACC-SEC-1, never ACC-SEC-2
        MvcResult accRes = mockMvc.perform(get("/api/accounts").header("Authorization", "Bearer " + c1Token))
                .andExpect(status().isOk())
                .andReturn();
        String accJson = accRes.getResponse().getContentAsString();
        assertTrue(accJson.contains("ACC-SEC-1"));
        assertFalse(accJson.contains("ACC-SEC-2"));

        // Customer 1 cannot access Customer 2's account or transactions
        mockMvc.perform(get("/api/accounts/ACC-SEC-2").header("Authorization", "Bearer " + c1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/accounts/customer/CUST-SEC-2").header("Authorization", "Bearer " + c1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/transactions/account/ACC-SEC-2").header("Authorization", "Bearer " + c1Token))
                .andExpect(status().isForbidden());

        // Customer 1 cannot withdraw from Customer 2's account
        mockMvc.perform(post("/api/transactions/withdraw")
                        .header("Authorization", "Bearer " + c1Token)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "transactionId", "TX-HACK-1",
                                "type", "WITHDRAWAL",
                                "sourceAccountId", "ACC-SEC-2",
                                "amount", 500
                        ))))
                .andExpect(status().isForbidden());

        // Customer 1 cannot access Admin endpoints
        mockMvc.perform(get("/api/admin/customers/stats").header("Authorization", "Bearer " + c1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/performance-tests/start").header("Authorization", "Bearer " + c1Token))
                .andExpect(status().isForbidden());
    }

    @Test
    void testRegistrationAndAccountApprovalWorkflow() throws Exception {
        String adminToken = loginAndGetToken("secadmin@bank.test", "Admin@123");

        // Register a new customer and check pending count increases
        MvcResult beforeStatsRes = mockMvc.perform(get("/api/admin/customers/stats")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        Map<String, Object> beforeStats = objectMapper.readValue(beforeStatsRes.getResponse().getContentAsString(), new TypeReference<>() {});
        long beforePending = ((Number) beforeStats.get("pendingCustomers")).longValue();

        mockMvc.perform(post("/api/auth/register")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "New Applicant",
                                "email", "applicant@bank.test",
                                "phone", "9333333333",
                                "password", "Applicant@123"
                        ))))
                .andExpect(status().isCreated());

        MvcResult afterStatsRes = mockMvc.perform(get("/api/admin/customers/stats")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        Map<String, Object> afterStats = objectMapper.readValue(afterStatsRes.getResponse().getContentAsString(), new TypeReference<>() {});
        long afterPending = ((Number) afterStats.get("pendingCustomers")).longValue();
        assertEquals(beforePending + 1, afterPending);

        // Customer submits an account request -> starts PENDING
        String c1Token = loginAndGetToken("custone@bank.test", "Pass@123");
        MvcResult reqRes = mockMvc.perform(post("/api/account-requests")
                        .header("Authorization", "Bearer " + c1Token)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountType", "CURRENT",
                                "initialDeposit", 5000,
                                "purpose", "Working Capital"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();

        Map<String, Object> createdReq = objectMapper.readValue(reqRes.getResponse().getContentAsString(), new TypeReference<>() {});
        String requestId = (String) createdReq.get("requestId");

        // Customer CANNOT approve their own request
        mockMvc.perform(post("/api/account-requests/" + requestId + "/approve")
                        .header("Authorization", "Bearer " + c1Token))
                .andExpect(status().isForbidden());

        // Admin approves request -> activates & assigns account number
        mockMvc.perform(post("/api/account-requests/" + requestId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.assignedAccountId").isNotEmpty());
    }

    @Test
    void testFrozenAccountAndSuspendedCustomerBlockTransactions() throws Exception {
        String adminToken = loginAndGetToken("secadmin@bank.test", "Admin@123");
        String c1Token = loginAndGetToken("custone@bank.test", "Pass@123");
        String c2Token = loginAndGetToken("custtwo@bank.test", "Pass@123");

        // Ensure ACC-SEC-1 and ACC-SEC-2 start ACTIVE with known balances
        Account acc1 = accountRepository.findById("ACC-SEC-1").orElseThrow();
        acc1.setStatus(AccountStatus.ACTIVE);
        acc1.setBalance(new BigDecimal("10000.00"));
        accountRepository.saveAndFlush(acc1);

        Account acc2 = accountRepository.findById("ACC-SEC-2").orElseThrow();
        acc2.setStatus(AccountStatus.ACTIVE);
        acc2.setBalance(new BigDecimal("25000.00"));
        accountRepository.saveAndFlush(acc2);

        // Admin freezes ACC-SEC-1
        mockMvc.perform(patch("/api/accounts/ACC-SEC-1/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "FROZEN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FROZEN"));

        // 1. Deposit into frozen ACC-SEC-1 must be blocked
        mockMvc.perform(post("/api/transactions/process")
                        .header("Authorization", "Bearer " + c1Token)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "transactionId", "TX-FRZ-DEP-1",
                                "type", "DEPOSIT",
                                "destinationAccountId", "ACC-SEC-1",
                                "amount", 500
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("TRANSACTION_REJECTED"));

        // 2. Withdrawal from frozen ACC-SEC-1 (including whitespace) must be blocked
        mockMvc.perform(post("/api/transactions/withdraw")
                        .header("Authorization", "Bearer " + c1Token)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "transactionId", "TX-FRZ-WDR-1",
                                "type", "WITHDRAWAL",
                                "sourceAccountId", " ACC-SEC-1 ",
                                "amount", 500
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("TRANSACTION_REJECTED"));

        // 3. Outgoing transfer from frozen ACC-SEC-1 must be blocked
        mockMvc.perform(post("/api/transactions/transfer")
                        .header("Authorization", "Bearer " + c1Token)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "transactionId", "TX-FRZ-TRF-OUT-1",
                                "type", "TRANSFER",
                                "sourceAccountId", "ACC-SEC-1",
                                "destinationAccountId", "ACC-SEC-2",
                                "amount", 500
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("TRANSACTION_REJECTED"));

        // 4. Incoming transfer into frozen ACC-SEC-1 from active ACC-SEC-2 must be blocked
        mockMvc.perform(post("/api/transactions/process")
                        .header("Authorization", "Bearer " + c2Token)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "transactionId", "TX-FRZ-TRF-IN-1",
                                "type", "TRANSFER",
                                "sourceAccountId", "ACC-SEC-2",
                                "destinationAccountId", "ACC-SEC-1",
                                "amount", 500
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("TRANSACTION_REJECTED"));

        // Verify balances remained completely untouched
        assertEquals(0, new BigDecimal("10000.00").compareTo(accountRepository.findById("ACC-SEC-1").orElseThrow().getBalance()));
        assertEquals(0, new BigDecimal("25000.00").compareTo(accountRepository.findById("ACC-SEC-2").orElseThrow().getBalance()));

        // Admin reactivates ACC-SEC-1 -> transactions succeed again
        mockMvc.perform(patch("/api/accounts/ACC-SEC-1/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ACTIVE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Admin suspends Customer 1 -> incoming transfer to ACC-SEC-1 must also be blocked
        mockMvc.perform(patch("/api/admin/customers/CUST-SEC-1/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "SUSPENDED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"));

        mockMvc.perform(post("/api/transactions/process")
                        .header("Authorization", "Bearer " + c2Token)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "transactionId", "TX-SUSP-TRF-IN-1",
                                "type", "TRANSFER",
                                "sourceAccountId", "ACC-SEC-2",
                                "destinationAccountId", "ACC-SEC-1",
                                "amount", 500
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("TRANSACTION_REJECTED"));

        // Restore Customer 1 status to ACTIVE
        mockMvc.perform(patch("/api/admin/customers/CUST-SEC-1/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ACTIVE"))))
                .andExpect(status().isOk());
    }

    @Test
    void testDefaultAdminsAndPlaintextSeededCustomerLogin() throws Exception {
        // Both provisioned admin credentials must authenticate and access admin summary
        String adminSysToken = loginAndGetToken("admin@bankingsystem.com", "Admin@123");
        mockMvc.perform(get("/api/admin/summary").header("Authorization", "Bearer " + adminSysToken))
                .andExpect(status().isOk());

        String adminAltToken = loginAndGetToken("admin@banking.com", "admin@123");
        mockMvc.perform(get("/api/admin/summary").header("Authorization", "Bearer " + adminAltToken))
                .andExpect(status().isOk());

        // Plaintext password inserted at runtime (like sql/seed_data.sql) must login and upgrade to BCrypt
        if (!customerRepository.existsById("CUST-PLAIN-1")) {
            customerRepository.saveAndFlush(Customer.builder()
                    .customerId("CUST-PLAIN-1")
                    .fullName("Plaintext Seed Customer")
                    .email("plainseed@bank.test")
                    .phone("9444444444")
                    .passwordHash("Pass@123")
                    .role(UserRole.CUSTOMER)
                    .status(CustomerStatus.ACTIVE)
                    .kycStatus("VERIFIED")
                    .isTest(false)
                    .build());
        }

        String custToken = loginAndGetToken("plainseed@bank.test", "Pass@123");
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + custToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("plainseed@bank.test"));

        Customer updated = customerRepository.findById("CUST-PLAIN-1").orElseThrow();
        assertTrue(updated.getPasswordHash().startsWith("$2"), "Plaintext password should upgrade to BCrypt on login");
    }

    @Test
    void testFiveSqlReportsAndPagedTransactions() throws Exception {
        String adminToken = loginAndGetToken("secadmin@bank.test", "Admin@123");
        String c1Token = loginAndGetToken("custone@bank.test", "Pass@123");

        for (String reportType : new String[]{
                "top-10-accounts",
                "failed-by-reason",
                "daily-by-type",
                "accounts-over-n",
                "customer-history"
        }) {
            mockMvc.perform(get("/api/admin/reports/" + reportType)
                            .param("page", "0")
                            .param("size", "5")
                            .param("minTransactions", "0")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.columns").isArray())
                    .andExpect(jsonPath("$.rows").isArray())
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(5));
        }

        // Old extra report types must no longer exist
        mockMvc.perform(get("/api/admin/reports/total-customers")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        // Paged transactions endpoint works for both Admin and Customer
        mockMvc.perform(get("/api/transactions/paged")
                        .param("page", "0")
                        .param("size", "5")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(5));

        mockMvc.perform(get("/api/transactions/paged")
                        .param("page", "0")
                        .param("size", "5")
                        .header("Authorization", "Bearer " + c1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page").value(0));
    }
}
