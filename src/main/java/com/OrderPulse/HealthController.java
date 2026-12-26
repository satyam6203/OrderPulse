package com.OrderPulse;

import com.OrderPulse.Dispatch.Service.DispatchQueueWorker;
import com.OrderPulse.Location.Service.LocationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class HealthController {

    private static final Instant STARTED_AT = Instant.now();

    private final DataSource dataSource;
    private final DispatchQueueWorker dispatchQueueWorker;
    private final LocationService locationService;

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        boolean dbUp = isDatabaseUp();
        long uptimeSeconds = Duration.between(STARTED_AT, Instant.now()).getSeconds();

        Map<String, Object> checks = new LinkedHashMap<>();
        checks.put("database", dbUp ? "UP" : "DOWN");
        checks.put("dispatchQueueSize", dispatchQueueWorker.getQueueSize());
        checks.put("activeIndexedRiders", locationService.getActiveIndexedCount());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", dbUp ? "UP" : "DEGRADED");
        body.put("service", "OrderPulse");
        body.put("timestamp", Instant.now().toString());
        body.put("uptimeSeconds", uptimeSeconds);
        body.put("checks", checks);

        return ResponseEntity.status(dbUp ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    private boolean isDatabaseUp() {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(2);
        } catch (Exception ex) {
            return false;
        }
    }
}
