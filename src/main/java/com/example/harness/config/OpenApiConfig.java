package com.example.harness.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 契约配置。
 *
 * <p>前端据此生成类型与 Mock：契约漂移由前端在编译期发现，而不是联调时才发现。
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI harnessOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Harness Order Service API")
                        .version("1.0.0")
                        .description("Java 微服务 AI 工程治理体系示例服务的接口契约")
                        .license(new License().name("Apache-2.0")))
                .addServersItem(new Server().url("/").description("当前服务"));
    }
}
