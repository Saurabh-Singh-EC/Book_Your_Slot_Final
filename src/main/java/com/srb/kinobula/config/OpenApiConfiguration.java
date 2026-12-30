package com.srb.kinobula.config;

import com.srb.kinobula.security.PublicRoutes;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Pageable;

/** The API documentation's title and login scheme; the endpoints themselves are generated from the controllers. */
@Configuration
public class OpenApiConfiguration {

    private static final String BEARER_TOKEN = "bearerToken";

    static {
        // Lists take only page and size: each has a fixed order, and ?sort= is ignored (service.Paging).
        SpringDocUtils.getConfig().replaceParameterObjectWithClass(Pageable.class, PageQuery.class);
    }

    /** How the documentation shows a list's paging; the defaults are spring.data.web.pageable's. */
    record PageQuery(
            @Schema(description = "Page number, from 0", defaultValue = "0", minimum = "0") Integer page,
            @Schema(description = "Items per page; larger values are capped at 100", defaultValue = "20", minimum = "1")
            Integer size) {
    }

    @Bean
    OpenAPI kinobulaOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Kinobula API").version("v1"))
                .components(new Components().addSecuritySchemes(BEARER_TOKEN,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }

    // Taken from PublicRoutes, the list the security filter uses, so the documentation cannot disagree with the real
    // access rules and no controller method needs an annotation.
    @Bean
    OpenApiCustomizer tokenRequirementFromPublicRoutes() {
        return openApi -> openApi.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
            if (!PublicRoutes.matches(method.name(), path)) {
                operation.addSecurityItem(new SecurityRequirement().addList(BEARER_TOKEN));
            }
        }));
    }
}
