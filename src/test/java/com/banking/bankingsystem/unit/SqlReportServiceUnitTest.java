package com.banking.bankingsystem.unit;

import com.banking.bankingsystem.service.SqlReportService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SqlReportServiceUnitTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private SqlReportService sqlReportService;

    @Test
    void unsupportedReportTypeThrowsException() {
        assertThrows(IllegalArgumentException.class, () ->
                sqlReportService.generateReport("total-customers", null, null, null, 5, false, 0, 10, null, "desc"));
    }

    @Test
    void allFiveRequiredReportsReturnPaginatedResults() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(2L);
        when(jdbcTemplate.queryForMap(anyString(), any(Object[].class))).thenReturn(Map.of("totalEntries", 2L));

        // 1. Top 10 accounts
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(
                Map.of("account_id", "ACC1001", "total_transactions", 4, "total_settled_volume", new BigDecimal("5000.00"))
        ));
        Map<String, Object> r1 = sqlReportService.generateReport("top-10-accounts", null, null, null, 5, false, 0, 10, null, "desc");
        assertEquals("1. Top 10 Accounts by Transaction Volume", r1.get("title"));
        assertEquals(1, ((Number) r1.get("totalPages")).intValue());

        // 2. Failed by reason
        Map<String, Object> r2 = sqlReportService.generateReport("failed-by-reason", null, null, null, 5, false, 0, 10, null, "desc");
        assertEquals("2. Failed Transactions Grouped by Reason", r2.get("title"));

        // 3. Daily by type
        Map<String, Object> r3 = sqlReportService.generateReport("daily-by-type", null, null, null, 5, false, 0, 10, null, "desc");
        assertEquals("3. Daily Transaction Amount by Type", r3.get("title"));

        // 4. Accounts over N transactions
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(
                Map.of("account_id", "ACC1001", "transaction_count", 8, "gross_monetary_flow", new BigDecimal("12000.00"))
        ));
        Map<String, Object> r4 = sqlReportService.generateReport("accounts-over-n", null, null, null, 3, false, 0, 10, null, "desc");
        assertEquals("4. Accounts with More Than 3 Transactions", r4.get("title"));

        // 5. Complete customer history
        Map<String, Object> r5 = sqlReportService.generateReport("customer-history", null, null, "CUST001", 5, false, 0, 10, null, "desc");
        assertEquals("5. Complete Transaction History for a Customer", r5.get("title"));
    }

    @Test
    void csvExportFormatsColumnsAndRows() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(1L);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(
                Map.of(
                        "account_id", "ACC1001",
                        "customer_name", "Tanvi Juneja",
                        "account_type", "SAVINGS",
                        "account_status", "ACTIVE",
                        "total_transactions", 3,
                        "successful_tx_count", 3,
                        "total_settled_volume", new BigDecimal("10000.00"),
                        "current_balance", new BigDecimal("10000.00")
                )
        ));

        byte[] csvBytes = sqlReportService.exportReportCsv("top-10-accounts", null, null, null, 5, false, null, "desc");
        String csv = new String(csvBytes, StandardCharsets.UTF_8);

        assertTrue(csv.contains("\"Account ID\",\"Customer\""));
        assertTrue(csv.contains("\"ACC1001\",\"Tanvi Juneja\""));
    }
}
