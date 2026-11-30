package com.trabalhaki.backend.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "Trabalhaki API",
                version = "2.0.0",
                description = "API REST & WebSocket/STOMP do ecossistema Trabalhaki — normalização semântica de competências, moderação anti-xingamento, motor de match explicado (0-100), chat em tempo real e sinalização WebRTC."
        )
)
@SecurityScheme(
        name = "bearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT"
)
public class OpenApiConfig {
}
