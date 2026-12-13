package com.apishield.gateway.repository;

import com.apishield.gateway.model.IpRule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface IpRuleRepository extends JpaRepository<IpRule, UUID> {}
