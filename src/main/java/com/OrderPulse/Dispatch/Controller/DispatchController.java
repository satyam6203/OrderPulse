package com.OrderPulse.Dispatch.Controller;

import com.OrderPulse.Dispatch.DTO.SurgeStatusResponse;
import com.OrderPulse.Dispatch.Service.DispatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dispatch")
@RequiredArgsConstructor
public class DispatchController {

    private final DispatchService dispatchService;

    @GetMapping("/surge")
    public ResponseEntity<SurgeStatusResponse> getSurgeStatus() {
        return ResponseEntity.ok(dispatchService.computeSurgeStatus());
    }
}
