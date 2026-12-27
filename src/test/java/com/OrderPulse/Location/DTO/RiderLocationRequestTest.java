package com.OrderPulse.Location.DTO;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class RiderLocationRequestTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void acceptsLatitudeAndLongitudeFields() {
        RiderLocationRequest req = objectMapper.readValue(
                "{\"latitude\":12.9716,\"longitude\":77.5946}",
                RiderLocationRequest.class
        );
        assertThat(req.latitude()).isEqualTo(12.9716);
        assertThat(req.longitude()).isEqualTo(77.5946);
    }

    @Test
    void acceptsLatAndLngAliases() {
        RiderLocationRequest req = objectMapper.readValue(
                "{\"lat\":12.9716,\"lng\":77.5946}",
                RiderLocationRequest.class
        );
        assertThat(req.latitude()).isEqualTo(12.9716);
        assertThat(req.longitude()).isEqualTo(77.5946);
    }
}
