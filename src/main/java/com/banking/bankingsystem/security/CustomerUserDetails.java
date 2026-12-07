package com.banking.bankingsystem.security;

import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

@Getter
public class CustomerUserDetails implements UserDetails {

    private final String customerId;
    private final String fullName;
    private final String email;
    private final String passwordHash;
    private final UserRole role;
    private final CustomerStatus status;
    private final String kycStatus;
    private final String rejectionReason;
    private final Collection<? extends GrantedAuthority> authorities;

    public CustomerUserDetails(Customer customer) {
        this.customerId = customer.getCustomerId();
        this.fullName = customer.getFullName();
        this.email = customer.getEmail();
        this.passwordHash = customer.getPasswordHash();
        this.role = customer.getRole();
        this.status = customer.getStatus();
        this.kycStatus = customer.getKycStatus();
        this.rejectionReason = customer.getRejectionReason();
        this.authorities = List.of(new SimpleGrantedAuthority("ROLE_" + customer.getRole().name()));
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return status != CustomerStatus.SUSPENDED;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return status != CustomerStatus.REJECTED && status != CustomerStatus.SUSPENDED;
    }
}
