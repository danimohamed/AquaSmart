package com.aquasmart.measurement;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Boots the service with the H2 test profile so that Flyway migrations,
 * repositories and OpenAPI generation are verified together.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MeasurementServiceApplicationTests {

    @Autowired
    private MockMvc mvc;

    @Test
    void contextLoadsAndFlywayCreatedTheSchema() {
        // If the context started, V1__measurement_schema.sql (H2-compatible) ran.
    }

    @Test
    @WithMockUser
    void seriesListingReturnsThePageEnvelope() throws Exception {
        mvc.perform(get("/api/series"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").isNumber())
                .andExpect(jsonPath("$.first").value(true));
    }

    @Test
    void apiRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/series")).andExpect(status().isUnauthorized());
    }

    @Test
    void healthEndpointIsPublic() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void openApiDocumentIsPublished() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value(org.hamcrest.Matchers.containsString("measurement-service")));
    }
}
