package com.OrderPulse.Restaurant.Controller;

import com.OrderPulse.Restaurant.DTO.RestaurantResponse;
import com.OrderPulse.Restaurant.Enums.RestaurantStatus;
import com.OrderPulse.Restaurant.Exception.RestaurantExceptionHandler;
import com.OrderPulse.Restaurant.Exception.RestaurantNotFoundException;
import com.OrderPulse.Restaurant.Service.RestaurantService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RestaurantControllerTest {

    @Mock
    private RestaurantService restaurantService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        RestaurantController controller = new RestaurantController(restaurantService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new RestaurantExceptionHandler())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();
    }

    @Test
    void createRestaurantReturns201WithLocationHeader() throws Exception {
        UUID restaurantId = UUID.randomUUID();
        RestaurantResponse response = new RestaurantResponse(
                restaurantId, UUID.randomUUID(), "Spice Garden", null, "North Indian", null,
                "100 MG Road", null, "Bengaluru", 12.9716, 77.5946,
                RestaurantStatus.OPEN, 20, false, Instant.now(), Instant.now()
        );
        when(restaurantService.createRestaurant(any(), any())).thenReturn(response);

        String body = """
                {
                  "name": "Spice Garden",
                  "cuisineType": "North Indian",
                  "addressLine1": "100 MG Road",
                  "city": "Bengaluru",
                  "latitude": 12.9716,
                  "longitude": 77.5946
                }
                """;

        mockMvc.perform(post("/api/restaurants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/api/restaurants/" + restaurantId)))
                .andExpect(jsonPath("$.id").value(restaurantId.toString()))
                .andExpect(jsonPath("$.status").value("OPEN"));
    }

    @Test
    void createRestaurantRejectsInvalidCoordinatesWithConsistentError() throws Exception {
        String body = """
                {
                  "name": "",
                  "addressLine1": "100 MG Road",
                  "city": "Bengaluru",
                  "latitude": 120.0,
                  "longitude": -200.0
                }
                """;

        mockMvc.perform(post("/api/restaurants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.name").exists())
                .andExpect(jsonPath("$.details.latitude").exists())
                .andExpect(jsonPath("$.details.longitude").exists());
    }

    @Test
    void getRestaurantReturns404And400OnBadId() throws Exception {
        UUID missingId = UUID.randomUUID();
        when(restaurantService.getRestaurant(missingId)).thenThrow(new RestaurantNotFoundException(missingId));

        mockMvc.perform(get("/api/restaurants/" + missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESTAURANT_NOT_FOUND"));

        mockMvc.perform(get("/api/restaurants/bad-id"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void addMenuItemRejectsNonPositivePrice() throws Exception {
        UUID restaurantId = UUID.randomUUID();
        String body = """
                {
                  "name": "Soup",
                  "price": 0
                }
                """;

        mockMvc.perform(post("/api/restaurants/" + restaurantId + "/menu")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.price").exists());
    }
}
