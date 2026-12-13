package com.apishield.gateway.service;

import com.apishield.gateway.model.RequestLog;
import com.apishield.gateway.model.SecurityEvent;
import com.apishield.gateway.repository.RequestLogRepository;
import com.apishield.gateway.repository.SecurityEventRepository;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import java.util.UUID;

@Service
public class SecurityEventPublisher {

    private final SecurityEventRepository eventRepository;
    private final RequestLogRepository requestLogRepository;

    public SecurityEventPublisher(SecurityEventRepository eventRepository,
                                  RequestLogRepository requestLogRepository) {
        this.eventRepository = eventRepository;
        this.requestLogRepository = requestLogRepository;
    }

    @Async
    public void publishSecurityEvent(UUID keyId, UUID routeId, String clientIp,
                                     String method, String path, String eventType,
                                     int statusCode, String ruleTriggered) {
        SecurityEvent ev = new SecurityEvent();
        ev.setKeyId(keyId);
        ev.setRouteId(routeId);
        ev.setClientIp(clientIp);
        ev.setHttpMethod(method);
        ev.setRequestPath(path);
        ev.setEventType(eventType);
        ev.setStatusCode((short) statusCode);
        ev.setRuleTriggered(ruleTriggered);
        eventRepository.save(ev);
    }

    @Async
    public void publishRequestLog(UUID keyId, UUID routeId, String clientIp,
                                  String method, int statusCode, int latencyMs,
                                  String rateDecision) {
        RequestLog log = new RequestLog();
        log.setKeyId(keyId);
        log.setRouteId(routeId);
        log.setClientIp(clientIp);
        log.setHttpMethod(method);
        log.setStatusCode(statusCode);
        log.setLatencyMs(latencyMs);
        log.setRateDecision(rateDecision);
        requestLogRepository.save(log);
    }
}
