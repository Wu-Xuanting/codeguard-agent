package com.codeguard;

import com.codeguard.config.CodeguardProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(CodeguardProperties.class)
public class CodeGuardApplication {

    public static void main(String[] args) {
        SpringApplication.run(CodeGuardApplication.class, args);
    }
}
