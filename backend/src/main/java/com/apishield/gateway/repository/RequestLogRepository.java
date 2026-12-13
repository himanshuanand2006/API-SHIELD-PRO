package com.apishield.gateway.repository;

import com.apishield.gateway.model.RequestLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface RequestLogRepository extends JpaRepository<RequestLog, Long> {
    List<RequestLog> findTop100ByOrderByLoggedAtDesc();
    long countByRateDecisionIgnoreCase(String rateDecision);
}
