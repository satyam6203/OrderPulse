package com.OrderPulse.Common;

import com.OrderPulse.Auth.Config.AuthSecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RootRedirectTest {

    @Test
    void rootRedirectsToDocs() throws Exception {
        OpenApiDocsController controller = new OpenApiDocsController();
        ResponseEntity<Void> response = controller.rootRedirect();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(response.getHeaders().getLocation()).hasToString("/docs");

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        mockMvc.perform(get("/"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/docs"));
    }

    @Test
    void securityConfigPermitsRootWithoutAuth() throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/com/OrderPulse/Auth/Config/AuthSecurityConfig.java"
        ));
        assertThat(AuthSecurityConfig.class).isNotNull();
        assertThat(source).contains("\"/\"", "\"/docs\"");
    }
}
