package com.example.harness.client;

import com.example.harness.client.dto.InventoryCheckRequest;
import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryItemRequest;
import com.example.harness.client.dto.InventoryReleaseRequest;
import com.example.harness.client.dto.InventoryReleaseResponse;
import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;

/**
 * 真实调用库存服务。
 *
 * <p>默认 profile 生效；{@code mock} profile 下由 {@link MockInventoryClient} 接管。
 * 超时在 {@code config/RestClientConfig} 中统一配置，失败统一翻译为本服务的业务异常。
 */
@Component
@Profile("!mock")
public class HttpInventoryClient implements InventoryClient {

    private static final Logger log = LoggerFactory.getLogger(HttpInventoryClient.class);

    private final RestClient restClient;

    public HttpInventoryClient(RestClient inventoryRestClient) {
        this.restClient = inventoryRestClient;
    }

    @Override
    public InventoryCheckResponse checkStock(List<InventoryItemRequest> items) {
        try {
            InventoryCheckResponse response = restClient.post()
                    .uri("/internal/inventory/check")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new InventoryCheckRequest(items))
                    .retrieve()
                    .body(InventoryCheckResponse.class);
            if (response == null) {
                throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "库存服务返回空响应");
            }
            return response;
        } catch (RestClientException ex) {
            log.error("调用库存服务失败", ex);
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "库存服务不可用: " + ex.getMessage());
        }
    }

    @Override
    public InventoryReleaseResponse releaseStock(InventoryReleaseRequest request) {
        try {
            InventoryReleaseResponse response = restClient.post()
                    .uri("/internal/inventory/release")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(InventoryReleaseResponse.class);
            if (response == null) {
                throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "库存服务返回空响应");
            }
            return response;
        } catch (RestClientException ex) {
            log.error("调用库存服务释放库存失败, requestId={}", request.requestId(), ex);
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "库存服务不可用: " + ex.getMessage());
        }
    }
}
