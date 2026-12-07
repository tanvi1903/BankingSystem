package com.banking.bankingsystem.service;

import com.banking.bankingsystem.entity.AdminAuditLog;
import com.banking.bankingsystem.repository.AdminAuditLogRepository;
import com.banking.bankingsystem.security.CustomerUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminAuditService {

    private final AdminAuditLogRepository adminAuditLogRepository;

    @Transactional
    public AdminAuditLog log(String entityType, String entityId, String action,
                             Authentication auth, String reason, String details) {
        String actorId = "SYSTEM";
        String actorEmail = "system@bankingsystem.com";
        if (auth != null && auth.getPrincipal() instanceof CustomerUserDetails user) {
            actorId = user.getCustomerId();
            actorEmail = user.getEmail();
        } else if (auth != null && auth.getName() != null) {
            actorEmail = auth.getName();
        }
        return logWithActor(entityType, entityId, action, actorId, actorEmail, reason, details);
    }

    @Transactional
    public AdminAuditLog logWithActor(String entityType, String entityId, String action,
                                      String actorId, String actorEmail, String reason, String details) {
        AdminAuditLog entry = AdminAuditLog.builder()
                .entityType(entityType)
                .entityId(entityId)
                .action(action)
                .actorId(actorId)
                .actorEmail(actorEmail)
                .reason(reason)
                .details(details)
                .build();
        return adminAuditLogRepository.save(entry);
    }
    
}
