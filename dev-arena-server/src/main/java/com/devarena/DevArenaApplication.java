package com.devarena;

import com.devarena.execution.model.ExecutionLimits;
import com.devarena.integration.IntegrationProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({ExecutionLimits.class, IntegrationProperties.class})
public class DevArenaApplication {

    public static void main(String[] args) {
        SpringApplication.run(DevArenaApplication.class, args);
    }
}
