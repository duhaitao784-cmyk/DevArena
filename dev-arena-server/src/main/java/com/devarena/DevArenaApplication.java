package com.devarena;

import java.time.Clock;

import com.devarena.execution.model.ExecutionLimits;
import com.devarena.integration.IntegrationProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@EnableConfigurationProperties({ExecutionLimits.class, IntegrationProperties.class})
public class DevArenaApplication {

    public static void main(String[] args) {
        SpringApplication.run(DevArenaApplication.class, args);
    }

    @Bean
    Clock applicationClock() {
        return Clock.systemUTC();
    }
}
