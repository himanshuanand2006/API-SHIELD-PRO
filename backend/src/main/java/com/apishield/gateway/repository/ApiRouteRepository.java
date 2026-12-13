package com.apishield.gateway.repository;

import com.apishield.gateway.model.ApiRoute;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface ApiRouteRepository extends JpaRepository<ApiRoute, UUID> {}
