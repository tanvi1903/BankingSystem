package com.banking.bankingsystem.entity;

import com.banking.bankingsystem.enums.AccountRequestStatus;
import com.banking.bankingsystem.enums.AccountType;
import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "account_request")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AccountRequest {

    @Id
    @Column(name = "request_id", length = 30)
    private String requestId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 20)
    @Builder.Default
    private AccountType accountType = AccountType.SAVINGS;

    @Column(name = "initial_deposit", nullable = false, precision = 19, scale = 4)
    @Builder.Default
    private BigDecimal initialDeposit = BigDecimal.ZERO;

    @Column(length = 255)
    private String purpose;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private AccountRequestStatus status = AccountRequestStatus.PENDING;

    @Column(name = "assigned_account_id", length = 20)
    private String assignedAccountId;

    @Column(name = "rejection_reason", length = 255)
    private String rejectionReason;

    @Column(name = "reviewed_by", length = 20)
    private String reviewedBy;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private LocalDateTime requestedAt;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @PrePersist
    protected void onCreate() {
        if (this.requestedAt == null) this.requestedAt = LocalDateTime.now();
        if (this.status == null) this.status = AccountRequestStatus.PENDING;
        if (this.initialDeposit == null) this.initialDeposit = BigDecimal.ZERO;
    }
}
