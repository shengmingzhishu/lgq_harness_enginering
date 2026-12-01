package com.example.harness;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 示例微服务入口。
 *
 * <p>本工程同时是三件事：
 * <ul>
 *   <li>AI 工程治理体系（Harness）的可运行载体；</li>
 *   <li>Hook 静态检查的测试靶子（故意写错会被门禁拦住）；</li>
 *   <li>前后端联调的契约样例（/v3/api-docs + docs/api-contract.md）。</li>
 * </ul>
 */
@SpringBootApplication
public class HarnessApplication {

    public static void main(String[] args) {
        SpringApplication.run(HarnessApplication.class, args);
    }
}
