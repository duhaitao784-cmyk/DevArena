package com.devarena;

import java.util.UUID;

import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 每个集成测试类都由 Testcontainers 单独启动 MySQL，禁止复用开发库。 */
@Testcontainers
@TestPropertySource("classpath:execution-defaults.properties")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
abstract class MySqlIntegrationTestSupport {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withDatabaseName("devarena")
            .withUsername("devarena_app")
            .withPassword(UUID.randomUUID().toString());

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("DEVARENA_DB_HOST", MYSQL::getHost);
        registry.add("DEVARENA_DB_PORT", MYSQL::getFirstMappedPort);
        registry.add("DEVARENA_DB_PASSWORD", MYSQL::getPassword);
    }
}
