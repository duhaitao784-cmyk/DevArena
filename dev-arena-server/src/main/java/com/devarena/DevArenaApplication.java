package com.devarena;

import com.devarena.execution.model.ExecutionLimits;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(ExecutionLimits.class)
public class DevArenaApplication {

    public static void main(String[] args) {
        SpringApplication.run(DevArenaApplication.class, args);
    }
}
