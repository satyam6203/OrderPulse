package com.OrderPulse;

import com.OrderPulse.Auth.Repository.AuthAuditLogRepository;
import com.OrderPulse.Auth.Repository.RefreshTokenRepository;
import com.OrderPulse.Auth.Repository.RevokedAccessTokenRepository;
import com.OrderPulse.Order.Repository.OrderItemRepository;
import com.OrderPulse.Order.Repository.OrderRepository;
import com.OrderPulse.Order.Repository.OrderStatusHistoryRepository;
import com.OrderPulse.Restaurant.Repository.MenuItemRepository;
import com.OrderPulse.Restaurant.Repository.RestaurantRepository;
import com.OrderPulse.User.Repository.UserAddressRepository;
import com.OrderPulse.User.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ApiEndToEndIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private OrderItemRepository orderItemRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private MenuItemRepository menuItemRepository;
    @Autowired
    private RestaurantRepository restaurantRepository;
    @Autowired
    private UserAddressRepository userAddressRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private RevokedAccessTokenRepository revokedAccessTokenRepository;
    @Autowired
    private AuthAuditLogRepository authAuditLogRepository;
    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void cleanDatabase() {
        orderStatusHistoryRepository.deleteAll();
        orderItemRepository.deleteAll();
        orderRepository.deleteAll();
        menuItemRepository.deleteAll();
        restaurantRepository.deleteAll();
        userAddressRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        revokedAccessTokenRepository.deleteAll();
        authAuditLogRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void authUserAndRestaurantApisWorkEndToEnd() throws Exception {
        // 1. Protected routes reject unauthenticated calls with consistent 401 JSON
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/restaurants"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        // 2. Auth: register blocks ADMIN self-registration
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Bad Admin","email":"admin@example.com","password":"password123","role":"ADMIN"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // 3. Auth: register customer, duplicate email -> 409, invalid body -> 400
        JsonNode customerReg = register("Alice Customer", "alice@example.com", "+919000000001", "password123", "CUSTOMER");
        String customerToken = customerReg.get("accessToken").asString();
        String customerRefresh = customerReg.get("refreshToken").asString();
        String customerId = customerReg.get("user").get("id").asString();

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Dup","email":"ALICE@example.com","password":"password123"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"","email":"bad","password":"123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.fullName").exists())
                .andExpect(jsonPath("$.details.email").exists())
                .andExpect(jsonPath("$.details.password").exists());

        // 4. Auth: /me works and never leaks passwordHash
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(customerId))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        // 5. Auth: login fails on wrong password & unknown email
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"wrongpassword"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"ghost@example.com","password":"password123"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        // 6. Auth: refresh rotates token, reuse revokes all active tokens
        MvcResult refreshRes = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(customerRefresh)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andReturn();
        JsonNode refreshed = objectMapper.readTree(refreshRes.getResponse().getContentAsString());
        String newRefresh = refreshed.get("refreshToken").asString();
        assertNotEquals(customerRefresh, newRefresh);

        // Reusing old refresh token triggers reuse detection
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(customerRefresh)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        // And the rotated token is now revoked as well
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(newRefresh)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        // 7. Auth: login succeeds again, change-password works and revokes old access token
        JsonNode loginNode = login("alice@example.com", "password123");
        String loginAccess = loginNode.get("accessToken").asString();

        mockMvc.perform(post("/api/auth/change-password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(loginAccess))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"wrongPassword","newPassword":"newPassword456"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        mockMvc.perform(post("/api/auth/change-password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(loginAccess))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"password123","newPassword":"newPassword456"}
                                """))
                .andExpect(status().isNoContent());

        // Old access token is now blacklisted
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(loginAccess)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));

        // Old password fails, new password succeeds
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"password123"}
                                """))
                .andExpect(status().isUnauthorized());

        JsonNode reloginNode = login("alice@example.com", "newPassword456");
        customerToken = reloginNode.get("accessToken").asString();
        String reloginRefresh = reloginNode.get("refreshToken").asString();

        // 8. User APIs: create, list/filter, get, patch, status, addresses, delete
        MvcResult createUserRes = mockMvc.perform(post("/api/users")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Bob Rider","email":"bob@example.com","phone":"+919000000002","password":"password123","role":"RIDER"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.role").value("RIDER"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        String riderId = objectMapper.readTree(createUserRes.getResponse().getContentAsString()).get("id").asString();

        mockMvc.perform(get("/api/users")
                        .param("role", "RIDER")
                        .param("status", "ACTIVE")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(riderId));

        mockMvc.perform(get("/api/users/{id}", riderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Bob Rider"));

        mockMvc.perform(get("/api/users/not-a-uuid")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        mockMvc.perform(patch("/api/users/{id}", riderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Bob Fast Rider","phone":"+919111111111"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Bob Fast Rider"))
                .andExpect(jsonPath("$.phone").value("+919111111111"));

        // Suspend rider and verify login is blocked (403 ACCOUNT_DISABLED)
        mockMvc.perform(patch("/api/users/{id}/status", riderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"SUSPENDED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"bob@example.com","password":"password123"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));

        // Addresses: first auto-default, second takes over default, update, list, delete promotes fallback
        MvcResult addr1Res = mockMvc.perform(post("/api/users/{id}/addresses", customerId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"label":"Home","addressLine1":"12 Main St","city":"Bengaluru","latitude":12.9716,"longitude":77.5946,"defaultAddress":false}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.defaultAddress").value(true))
                .andReturn();
        String addr1Id = objectMapper.readTree(addr1Res.getResponse().getContentAsString()).get("id").asString();

        MvcResult addr2Res = mockMvc.perform(post("/api/users/{id}/addresses", customerId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"label":"Work","addressLine1":"42 MG Road","city":"Bengaluru","latitude":12.9756,"longitude":77.6066,"defaultAddress":true}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.defaultAddress").value(true))
                .andReturn();
        String addr2Id = objectMapper.readTree(addr2Res.getResponse().getContentAsString()).get("id").asString();

        mockMvc.perform(get("/api/users/{id}/addresses", customerId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(addr2Id))
                .andExpect(jsonPath("$[0].defaultAddress").value(true))
                .andExpect(jsonPath("$[1].id").value(addr1Id))
                .andExpect(jsonPath("$[1].defaultAddress").value(false));

        mockMvc.perform(put("/api/users/{id}/addresses/{addrId}", customerId, addr1Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"label":"Home Updated","addressLine1":"14 Main St","city":"Bengaluru","latitude":12.9717,"longitude":77.5947}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("Home Updated"));

        mockMvc.perform(get("/api/users/{id}/addresses/{addrId}", customerId, addr1Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addressLine1").value("14 Main St"));

        // Switch default back to addr1
        mockMvc.perform(patch("/api/users/{id}/addresses/{addrId}/default", customerId, addr1Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultAddress").value(true));

        // Delete default addr1 -> addr2 is promoted to default
        mockMvc.perform(delete("/api/users/{id}/addresses/{addrId}", customerId, addr1Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/users/{id}/addresses", customerId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(addr2Id))
                .andExpect(jsonPath("$[0].defaultAddress").value(true));

        // Soft-deactivate rider
        mockMvc.perform(delete("/api/users/{id}", riderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/users/{id}", riderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"));

        // 9. Restaurant APIs: role & ownership enforcement, CRUD, status, menu management
        JsonNode owner1 = register("Owner One", "owner1@example.com", null, "password123", "RESTAURANT");
        String owner1Token = owner1.get("accessToken").asString();
        JsonNode owner2 = register("Owner Two", "owner2@example.com", null, "password123", "RESTAURANT");
        String owner2Token = owner2.get("accessToken").asString();

        // Customer cannot create restaurant -> 403
        mockMvc.perform(post("/api/restaurants")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"No Access","addressLine1":"1 St","city":"Bengaluru","latitude":12.9,"longitude":77.6}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        MvcResult restRes = mockMvc.perform(post("/api/restaurants")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner1Token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Spice Garden","cuisineType":"North Indian","addressLine1":"100 MG Road","city":"Bengaluru","latitude":12.9716,"longitude":77.5946,"avgPrepTimeMinutes":18}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.avgPrepTimeMinutes").value(18))
                .andReturn();
        String restaurantId = objectMapper.readTree(restRes.getResponse().getContentAsString()).get("id").asString();

        // Other owner cannot modify restaurant -> 403
        mockMvc.perform(patch("/api/restaurants/{id}", restaurantId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner2Token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Stolen"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // Customer can browse restaurants
        mockMvc.perform(get("/api/restaurants")
                        .param("status", "OPEN")
                        .param("city", "bengaluru")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(restaurantId));

        mockMvc.perform(get("/api/restaurants/mine")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner1Token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(restaurantId));

        mockMvc.perform(get("/api/restaurants/{id}", restaurantId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Spice Garden"));

        // Owner updates restaurant & status
        mockMvc.perform(patch("/api/restaurants/{id}", restaurantId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner1Token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Spice Garden Bistro","avgPrepTimeMinutes":22}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Spice Garden Bistro"))
                .andExpect(jsonPath("$.avgPrepTimeMinutes").value(22));

        mockMvc.perform(patch("/api/restaurants/{id}/status", restaurantId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner1Token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"PAUSED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"));

        // Menu items: add 2, verify price scale, toggle availability, filter, update, delete
        MvcResult item1Res = mockMvc.perform(post("/api/restaurants/{id}/menu", restaurantId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner1Token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Paneer Tikka","category":"Starters","price":249.5,"veg":true,"prepTimeMinutes":12}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.price").value(249.5))
                .andExpect(jsonPath("$.available").value(true))
                .andReturn();
        String item1Id = objectMapper.readTree(item1Res.getResponse().getContentAsString()).get("id").asString();

        MvcResult item2Res = mockMvc.perform(post("/api/restaurants/{id}/menu", restaurantId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner1Token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Chicken Biryani","category":"Mains","price":320.00,"veg":false}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String item2Id = objectMapper.readTree(item2Res.getResponse().getContentAsString()).get("id").asString();

        mockMvc.perform(patch("/api/restaurants/{id}/menu/{itemId}/availability", restaurantId, item2Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner1Token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"available":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));

        mockMvc.perform(get("/api/restaurants/{id}/menu", restaurantId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(get("/api/restaurants/{id}/menu", restaurantId)
                        .param("availableOnly", "true")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(item1Id));

        mockMvc.perform(put("/api/restaurants/{id}/menu/{itemId}", restaurantId, item1Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner1Token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Paneer Tikka Masala","category":"Mains","price":299.99,"available":true,"veg":true,"prepTimeMinutes":16}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Paneer Tikka Masala"))
                .andExpect(jsonPath("$.price").value(299.99));

        mockMvc.perform(get("/api/restaurants/{id}/menu/{itemId}", restaurantId, item1Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Paneer Tikka Masala"));

        mockMvc.perform(delete("/api/restaurants/{id}/menu/{itemId}", restaurantId, item2Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner1Token)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/restaurants/{id}/menu/{itemId}", restaurantId, item2Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MENU_ITEM_NOT_FOUND"));

        // 10. Auth: logout revokes both refresh and access tokens
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(reloginRefresh)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(reloginRefresh)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        // Verify audit logs persisted across successes and failures
        assertTrue(authAuditLogRepository.count() >= 10);
        assertFalse(revokedAccessTokenRepository.findAll().isEmpty());
        assertEquals(2, userRepository.findAll().stream().filter(u -> u.getEmail().startsWith("owner")).count());
    }

    private JsonNode register(String name, String email, String phone, String password, String role) throws Exception {
        String phoneJson = phone == null ? "null" : "\"" + phone + "\"";
        String body = """
                {"fullName":"%s","email":"%s","phone":%s,"password":"%s","role":"%s"}
                """.formatted(name, email, phoneJson, password, role);

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode login(String email, String password) throws Exception {
        String body = """
                {"email":"%s","password":"%s"}
                """.formatted(email, password);

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}
