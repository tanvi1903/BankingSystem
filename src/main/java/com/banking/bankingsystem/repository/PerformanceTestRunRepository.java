package com.banking.bankingsystem.repository;

import com.banking.bankingsystem.entity.PerformanceTestRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PerformanceTestRunRepository extends JpaRepository<PerformanceTestRun, String> {
    List<PerformanceTestRun> findAllByOrderByStartedAtDesc();
}
