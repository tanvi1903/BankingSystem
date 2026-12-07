package com.banking.bankingsystem.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class SqlReportService {

    private final JdbcTemplate jdbcTemplate;

    public Map<String, Object> generateReport(
            String reportType,
            String startDate,
            String endDate,
            String customerId,
            int minTransactions,
            boolean includeTest,
            int page,
            int size,
            String sortBy,
            String sortDir) {

        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        int safeMinTx = Math.max(0, minTransactions);
        String dir = "asc".equalsIgnoreCase(sortDir) ? "ASC" : "DESC";

        String startTs = (startDate != null && !startDate.isBlank()) ? startDate.trim() + " 00:00:00" : null;
        String endTs = (endDate != null && !endDate.isBlank()) ? endDate.trim() + " 23:59:59" : null;
        String custFilter = (customerId != null && !customerId.isBlank() && !"ALL".equalsIgnoreCase(customerId))
                ? customerId.trim().toUpperCase() : null;

        return switch (reportType) {
            case "top-10-accounts" -> reportTop10Accounts(startTs, endTs, custFilter, includeTest, safePage, safeSize, sortBy, dir);
            case "failed-by-reason" -> reportFailedByReason(startTs, endTs, custFilter, includeTest, safePage, safeSize, sortBy, dir);
            case "daily-by-type" -> reportDailyByType(startTs, endTs, custFilter, includeTest, safePage, safeSize, sortBy, dir);
            case "accounts-over-n" -> reportAccountsOverN(safeMinTx, startTs, endTs, custFilter, includeTest, safePage, safeSize, sortBy, dir);
            case "customer-history" -> reportCustomerHistory(startTs, endTs, custFilter, includeTest, safePage, safeSize, sortBy, dir);
            default -> throw new IllegalArgumentException("Unsupported report type: " + reportType);
        };
    }

    public byte[] exportReportCsv(
            String reportType, String startDate, String endDate, String customerId,
            int minTransactions, boolean includeTest, String sortBy, String sortDir) {

        Map<String, Object> report = generateReport(
                reportType, startDate, endDate, customerId, minTransactions, includeTest, 0, 1000, sortBy, sortDir);

        @SuppressWarnings("unchecked")
        List<Map<String, String>> columns = (List<Map<String, String>>) report.get("columns");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) report.get("rows");

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(csvEscape(columns.get(i).get("label")));
        }
        sb.append('\n');

        for (Map<String, Object> row : rows) {
            for (int i = 0; i < columns.size(); i++) {
                if (i > 0) sb.append(',');
                Object val = row.get(columns.get(i).get("key"));
                sb.append(csvEscape(val != null ? val.toString() : ""));
            }
            sb.append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String csvEscape(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    // 1. Top 10 accounts by transaction volume
    private Map<String, Object> reportTop10Accounts(String startTs, String endTs, String custFilter,
                                                    boolean includeTest, int page, int size, String sortBy, String dir) {
        StringBuilder accWhere = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();

        StringBuilder txCond = new StringBuilder("1=1");
        if (!includeTest) {
            accWhere.append(" AND a.is_test = 0");
            txCond.append(" AND t.is_test = 0");
        }
        if (startTs != null) {
            txCond.append(" AND t.created_at >= ?");
            params.add(startTs);
        }
        if (endTs != null) {
            txCond.append(" AND t.created_at <= ?");
            params.add(endTs);
        }
        if (custFilter != null) {
            accWhere.append(" AND a.customer_id = ?");
            params.add(custFilter);
        }

        String sortCol = switch (sortBy != null ? sortBy : "") {
            case "account_id", "customer_name", "account_type", "account_status",
                 "total_transactions", "successful_tx_count", "current_balance" -> sortBy;
            default -> "total_settled_volume";
        };

        List<Object> countParams = new ArrayList<>();
        StringBuilder countWhere = new StringBuilder(" WHERE 1=1");
        if (!includeTest) countWhere.append(" AND a.is_test = 0");
        if (custFilter != null) {
            countWhere.append(" AND a.customer_id = ?");
            countParams.add(custFilter);
        }
        long rawTotal = queryCount("SELECT COUNT(*) FROM account a" + countWhere, countParams);
        long total = Math.min(10L, rawTotal);

        int offset = page * size;
        int effectiveLimit = (int) Math.max(0, Math.min(size, total - offset));

        List<Map<String, Object>> rows;
        if (effectiveLimit == 0) {
            rows = List.of();
        } else {
            String dataSql = """
                SELECT a.account_id,
                       c.full_name AS customer_name,
                       a.account_type,
                       a.status AS account_status,
                       COUNT(t.id) AS total_transactions,
                       SUM(CASE WHEN t.status = 'SUCCESS' THEN 1 ELSE 0 END) AS successful_tx_count,
                       COALESCE(SUM(CASE WHEN t.status = 'SUCCESS' THEN t.amount ELSE 0 END), 0) AS total_settled_volume,
                       a.balance AS current_balance
                FROM account a
                JOIN customer c ON c.customer_id = a.customer_id
                LEFT JOIN transactions t
                  ON (t.source_account_id = a.account_id OR t.destination_account_id = a.account_id)
                 AND """ + " " + txCond + " " + accWhere + " " + """
                GROUP BY a.account_id, c.full_name, a.account_type, a.status, a.balance
                ORDER BY """ + " " + sortCol + " " + dir + ", total_transactions DESC LIMIT ? OFFSET ?";

            List<Object> pageParams = new ArrayList<>(params);
            pageParams.add(effectiveLimit);
            pageParams.add(offset);
            rows = jdbcTemplate.queryForList(dataSql, pageParams.toArray());
        }

        List<Map<String, Object>> chartRows = rows.stream().limit(10).map(r -> {
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("label", r.get("account_id"));
            pt.put("value", r.get("total_settled_volume"));
            return pt;
        }).toList();

        long pageTxCount = rows.stream().mapToLong(r -> ((Number) r.get("total_transactions")).longValue()).sum();
        double pageVolume = rows.stream().mapToDouble(r -> ((Number) r.get("total_settled_volume")).doubleValue()).sum();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("topAccountsReturned", total);
        summary.put("transactionsOnPage", pageTxCount);
        summary.put("settledVolumeOnPage", Math.round(pageVolume * 100.0) / 100.0);

        return buildResult(
                "1. Top 10 Accounts by Transaction Volume",
                List.of(
                        col("account_id", "Account ID"),
                        col("customer_name", "Customer"),
                        col("account_type", "Type"),
                        col("account_status", "Status"),
                        col("total_transactions", "Total Tx"),
                        col("successful_tx_count", "Success Tx"),
                        col("total_settled_volume", "Settled Volume (₹)"),
                        col("current_balance", "Balance (₹)")
                ),
                rows, summary, chartRows, total, page, size);
    }

    // 2. Failed transactions grouped by reason
    private Map<String, Object> reportFailedByReason(String startTs, String endTs, String custFilter,
                                                     boolean includeTest, int page, int size, String sortBy, String dir) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (!includeTest) {
            where.append(" AND (t.is_test IS NULL OR t.is_test = 0)");
        }
        if (startTs != null) {
            where.append(" AND ft.failed_at >= ?");
            params.add(startTs);
        }
        if (endTs != null) {
            where.append(" AND ft.failed_at <= ?");
            params.add(endTs);
        }
        if (custFilter != null) {
            where.append("""
                 AND (ft.source_account_id IN (SELECT account_id FROM account WHERE customer_id = ?)
                      OR ft.destination_account_id IN (SELECT account_id FROM account WHERE customer_id = ?))""");
            params.add(custFilter);
            params.add(custFilter);
        }

        String sortCol = switch (sortBy != null ? sortBy : "") {
            case "error_category", "failure_reason", "transaction_status",
                 "total_attempted_amount", "last_seen_at" -> sortBy;
            default -> "failure_count";
        };

        long total = queryCount("""
            SELECT COUNT(*) FROM (
                SELECT ft.error_category, ft.failure_reason, COALESCE(t.status, 'REJECTED') AS st
                FROM failed_transaction ft
                LEFT JOIN transactions t ON t.transaction_id = ft.transaction_id
            """ + where + " GROUP BY ft.error_category, ft.failure_reason, COALESCE(t.status, 'REJECTED')) sub", params);

        String dataSql = """
            SELECT ft.error_category,
                   ft.failure_reason,
                   COALESCE(t.status, 'REJECTED') AS transaction_status,
                   COUNT(*) AS failure_count,
                   COALESCE(SUM(ft.amount), 0) AS total_attempted_amount,
                   MAX(ft.failed_at) AS last_seen_at
            FROM failed_transaction ft
            LEFT JOIN transactions t ON t.transaction_id = ft.transaction_id
            """ + where + " " + """
            GROUP BY ft.error_category, ft.failure_reason, COALESCE(t.status, 'REJECTED')
            ORDER BY """ + " " + sortCol + " " + dir + " LIMIT ? OFFSET ?";

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add(page * size);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(dataSql, pageParams.toArray());

        Map<String, Object> summary = jdbcTemplate.queryForMap("""
            SELECT COUNT(*) AS totalFailedTx,
                   COUNT(DISTINCT ft.failure_reason) AS distinctReasons,
                   COALESCE(SUM(ft.amount), 0) AS totalAttemptedAmount
            FROM failed_transaction ft
            LEFT JOIN transactions t ON t.transaction_id = ft.transaction_id""" + where, params.toArray());

        List<Map<String, Object>> chartRows = toChartPoints(jdbcTemplate.queryForList("""
            SELECT ft.error_category AS label, COUNT(*) AS chart_val
            FROM failed_transaction ft
            LEFT JOIN transactions t ON t.transaction_id = ft.transaction_id""" + where + " GROUP BY ft.error_category ORDER BY chart_val DESC",
                params.toArray()));

        return buildResult(
                "2. Failed Transactions Grouped by Reason",
                List.of(
                        col("error_category", "Error Category"),
                        col("failure_reason", "Failure Reason"),
                        col("transaction_status", "Status"),
                        col("failure_count", "Occurrences"),
                        col("total_attempted_amount", "Attempted Amount (₹)"),
                        col("last_seen_at", "Last Seen")
                ),
                rows, summary, chartRows, total, page, size);
    }

    // 3. Daily transaction amount by type
    private Map<String, Object> reportDailyByType(String startTs, String endTs, String custFilter,
                                                  boolean includeTest, int page, int size, String sortBy, String dir) {
        StringBuilder where = new StringBuilder(" WHERE t.status = 'SUCCESS'");
        List<Object> params = new ArrayList<>();
        if (!includeTest) {
            where.append(" AND t.is_test = 0");
        }
        if (startTs != null) {
            where.append(" AND t.created_at >= ?");
            params.add(startTs);
        }
        if (endTs != null) {
            where.append(" AND t.created_at <= ?");
            params.add(endTs);
        }
        if (custFilter != null) {
            where.append("""
                 AND (t.source_account_id IN (SELECT account_id FROM account WHERE customer_id = ?)
                      OR t.destination_account_id IN (SELECT account_id FROM account WHERE customer_id = ?))""");
            params.add(custFilter);
            params.add(custFilter);
        }

        String sortCol = switch (sortBy != null ? sortBy : "") {
            case "transaction_type", "settled_count", "total_amount", "avg_amount", "max_amount" -> sortBy;
            default -> "business_date";
        };

        long total = queryCount("""
            SELECT COUNT(*) FROM (
                SELECT CAST(t.created_at AS DATE) AS d, t.type
                FROM transactions t
            """ + where + " GROUP BY CAST(t.created_at AS DATE), t.type) sub", params);

        String dataSql = """
            SELECT CAST(t.created_at AS DATE) AS business_date,
                   t.type AS transaction_type,
                   COUNT(*) AS settled_count,
                   COALESCE(SUM(t.amount), 0) AS total_amount,
                   ROUND(COALESCE(AVG(t.amount), 0), 2) AS avg_amount,
                   COALESCE(MAX(t.amount), 0) AS max_amount
            FROM transactions t
            """ + where + " " + """
            GROUP BY CAST(t.created_at AS DATE), t.type
            ORDER BY """ + " " + sortCol + " " + dir + ", total_amount DESC LIMIT ? OFFSET ?";

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add(page * size);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(dataSql, pageParams.toArray());

        Map<String, Object> summary = jdbcTemplate.queryForMap("""
            SELECT COUNT(*) AS totalSettledTx,
                   COALESCE(SUM(t.amount), 0) AS totalSettledAmount,
                   ROUND(COALESCE(AVG(t.amount), 0), 2) AS avgAmount
            FROM transactions t""" + where, params.toArray());

        List<Map<String, Object>> chartRows = toChartPoints(jdbcTemplate.queryForList("""
            SELECT t.type AS label, COALESCE(SUM(t.amount), 0) AS chart_val
            FROM transactions t""" + where + " GROUP BY t.type ORDER BY chart_val DESC",
                params.toArray()));

        return buildResult(
                "3. Daily Transaction Amount by Type",
                List.of(
                        col("business_date", "Date"),
                        col("transaction_type", "Type"),
                        col("settled_count", "Settled Count"),
                        col("total_amount", "Total Amount (₹)"),
                        col("avg_amount", "Avg Amount (₹)"),
                        col("max_amount", "Max Amount (₹)")
                ),
                rows, summary, chartRows, total, page, size);
    }

    // 4. Accounts with more than N transactions
    private Map<String, Object> reportAccountsOverN(int minTransactions, String startTs, String endTs,
                                                    String custFilter, boolean includeTest,
                                                    int page, int size, String sortBy, String dir) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (!includeTest) {
            where.append(" AND a.is_test = 0 AND t.is_test = 0");
        }
        if (startTs != null) {
            where.append(" AND t.created_at >= ?");
            params.add(startTs);
        }
        if (endTs != null) {
            where.append(" AND t.created_at <= ?");
            params.add(endTs);
        }
        if (custFilter != null) {
            where.append(" AND a.customer_id = ?");
            params.add(custFilter);
        }

        List<Object> havingParams = new ArrayList<>(params);
        havingParams.add(minTransactions);

        String sortCol = switch (sortBy != null ? sortBy : "") {
            case "account_id", "customer_name", "account_status", "gross_monetary_flow", "current_balance" -> sortBy;
            default -> "transaction_count";
        };

        long total = queryCount("""
            SELECT COUNT(*) FROM (
                SELECT a.account_id
                FROM account a
                JOIN customer c ON c.customer_id = a.customer_id
                JOIN transactions t ON (t.source_account_id = a.account_id OR t.destination_account_id = a.account_id)
            """ + where + " GROUP BY a.account_id HAVING COUNT(t.id) > ?) sub", havingParams);

        String dataSql = """
            SELECT a.account_id,
                   c.full_name AS customer_name,
                   a.status AS account_status,
                   COUNT(t.id) AS transaction_count,
                   COALESCE(SUM(t.amount), 0) AS gross_monetary_flow,
                   a.balance AS current_balance
            FROM account a
            JOIN customer c ON c.customer_id = a.customer_id
            JOIN transactions t ON (t.source_account_id = a.account_id OR t.destination_account_id = a.account_id)
            """ + where + " " + """
            GROUP BY a.account_id, c.full_name, a.status, a.balance
            HAVING COUNT(t.id) > ?
            ORDER BY """ + " " + sortCol + " " + dir + " LIMIT ? OFFSET ?";

        List<Object> pageParams = new ArrayList<>(havingParams);
        pageParams.add(size);
        pageParams.add(page * size);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(dataSql, pageParams.toArray());

        List<Map<String, Object>> chartRows = rows.stream().limit(10).map(r -> {
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("label", r.get("account_id"));
            pt.put("value", r.get("transaction_count"));
            return pt;
        }).toList();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("thresholdN", minTransactions);
        summary.put("matchingAccounts", total);
        summary.put("pageTotalFlow", Math.round(
                rows.stream().mapToDouble(r -> ((Number) r.get("gross_monetary_flow")).doubleValue()).sum() * 100.0) / 100.0);

        return buildResult(
                "4. Accounts with More Than " + minTransactions + " Transactions",
                List.of(
                        col("account_id", "Account ID"),
                        col("customer_name", "Customer"),
                        col("account_status", "Status"),
                        col("transaction_count", "Tx Count"),
                        col("gross_monetary_flow", "Gross Flow (₹)"),
                        col("current_balance", "Balance (₹)")
                ),
                rows, summary, chartRows, total, page, size);
    }

    // 5. Complete transaction history for a customer
    private Map<String, Object> reportCustomerHistory(String startTs, String endTs, String custFilter,
                                                      boolean includeTest, int page, int size, String sortBy, String dir) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (!includeTest) {
            where.append(" AND a.is_test = 0 AND t.is_test = 0");
        }
        if (custFilter != null) {
            where.append(" AND c.customer_id = ?");
            params.add(custFilter);
        }
        if (startTs != null) {
            where.append(" AND t.created_at >= ?");
            params.add(startTs);
        }
        if (endTs != null) {
            where.append(" AND t.created_at <= ?");
            params.add(endTs);
        }

        String sortCol = switch (sortBy != null ? sortBy : "") {
            case "customer_id", "account_id", "transaction_id", "transaction_type",
                 "amount", "status", "channel" -> switch (sortBy) {
                case "customer_id" -> "c.customer_id";
                case "account_id" -> "a.account_id";
                case "transaction_type" -> "t.type";
                default -> "t." + sortBy;
            };
            default -> "t.created_at";
        };

        String baseFrom = """
            FROM customer c
            JOIN account a ON a.customer_id = c.customer_id
            JOIN transactions t ON (t.source_account_id = a.account_id OR t.destination_account_id = a.account_id)
            LEFT JOIN transaction_audit ta ON ta.transaction_id = t.transaction_id
            LEFT JOIN failed_transaction ft ON ft.transaction_id = t.transaction_id
            """;

        long total = queryCount("SELECT COUNT(*) " + baseFrom + where, params);

        String dataSql = """
            SELECT c.customer_id,
                   c.full_name AS customer_name,
                   a.account_id,
                   t.transaction_id,
                   t.type AS transaction_type,
                   t.channel,
                   t.source_account_id,
                   t.destination_account_id,
                   t.amount,
                   t.status,
                   ta.before_balance,
                   ta.after_balance,
                   ta.duration_ms,
                   ft.failure_reason,
                   t.created_at
            """ + baseFrom + where + " ORDER BY " + sortCol + " " + dir + " LIMIT ? OFFSET ?";

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add(page * size);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(dataSql, pageParams.toArray());

        Map<String, Object> summary = jdbcTemplate.queryForMap("""
            SELECT COUNT(*) AS totalEntries,
                   SUM(CASE WHEN t.status = 'SUCCESS' THEN 1 ELSE 0 END) AS successCount,
                   SUM(CASE WHEN t.status != 'SUCCESS' THEN 1 ELSE 0 END) AS failedOrRejectedCount,
                   COALESCE(SUM(CASE WHEN t.status = 'SUCCESS' THEN t.amount ELSE 0 END), 0) AS settledVolume
            """ + baseFrom + where, params.toArray());

        List<Map<String, Object>> chartRows = toChartPoints(jdbcTemplate.queryForList("""
            SELECT t.status AS label, COUNT(*) AS chart_val
            """ + baseFrom + where + " GROUP BY t.status ORDER BY chart_val DESC",
                params.toArray()));

        return buildResult(
                "5. Complete Transaction History for a Customer",
                List.of(
                        col("customer_id", "Customer ID"),
                        col("customer_name", "Customer"),
                        col("account_id", "Account"),
                        col("transaction_id", "Transaction ID"),
                        col("transaction_type", "Type"),
                        col("channel", "Channel"),
                        col("source_account_id", "Source"),
                        col("destination_account_id", "Destination"),
                        col("amount", "Amount (₹)"),
                        col("status", "Status"),
                        col("before_balance", "Before (₹)"),
                        col("after_balance", "After (₹)"),
                        col("failure_reason", "Failure Reason"),
                        col("created_at", "Timestamp")
                ),
                rows, summary, chartRows, total, page, size);
    }

    private List<Map<String, Object>> toChartPoints(List<Map<String, Object>> rawRows) {
        return rawRows.stream().map(r -> {
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("label", r.get("label"));
            pt.put("value", r.get("chart_val"));
            return pt;
        }).toList();
    }

    private long queryCount(String sql, List<Object> params) {
        Long count = jdbcTemplate.queryForObject(sql, Long.class, params.toArray());
        return count != null ? count : 0L;
    }

    private Map<String, String> col(String key, String label) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        return m;
    }

    private Map<String, Object> buildResult(
            String title,
            List<Map<String, String>> columns,
            List<Map<String, Object>> rows,
            Map<String, Object> summary,
            List<Map<String, Object>> chartData,
            long totalElements,
            int page,
            int size) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("title", title);
        result.put("generatedAt", LocalDate.now().toString());
        result.put("columns", columns);
        result.put("rows", rows);
        result.put("summary", summary);
        result.put("chartData", chartData);
        result.put("totalElements", totalElements);
        result.put("page", page);
        result.put("size", size);
        result.put("totalPages", (int) Math.ceil((double) totalElements / size));
        return result;
    }
}
