package com.example.harness.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * 外部服务 HTTP 客户端配置。
 *
 * <p>连接超时与读超时必须显式设置：不设默认就是无限等待，
 * 一个慢的下游能把整个服务的线程池拖垮。
 */
@Configuration
public class RestClientConfig {

    @Bean
    public RestClient inventoryRestClient(RestClient.Builder builder,
                                          @Value("${inventory.base-url}") String baseUrl,
                                          @Value("${inventory.connect-timeout-ms:1000}") long connectTimeoutMs,
                                          @Value("${inventory.read-timeout-ms:2000}") long readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return builder
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }
}
