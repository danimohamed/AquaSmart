package com.aquasmart.common.api;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 document with an explicit title/description/version and the HTTP
 * Basic scheme, so Swagger UI can call the protected endpoints directly.
 */
@Configuration
public class OpenApiConfig {

    private static final String BASIC_AUTH = "basicAuth";

    @Bean
    public OpenAPI aquasmartOpenApi(
            @Value("${aquasmart.service.name:aquasmart}") String serviceName,
            @Value("${aquasmart.service.description:AquaSmart microservice}") String description,
            @Value("${aquasmart.service.version:1.0.0}") String version) {
        return new OpenAPI()
                .info(new Info()
                        .title("AquaSmart — " + serviceName)
                        .description(description)
                        .version(version)
                        .contact(new Contact().name("AquaSmart"))
                        .license(new License().name("Academic research project")))
                .components(new Components().addSecuritySchemes(BASIC_AUTH,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("basic")
                                .description("HTTP Basic credentials from the environment "
                                        + "(AQUASMART_API_USER / AQUASMART_API_ADMIN_PASSWORD)")))
                .addSecurityItem(new SecurityRequirement().addList(BASIC_AUTH));
    }
}
