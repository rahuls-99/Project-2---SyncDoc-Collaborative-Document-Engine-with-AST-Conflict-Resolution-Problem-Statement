package com.syncdoc.backend;
import com.syncdoc.backend.config.BlockLockProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(BlockLockProperties.class)
public class SyncdocBackendApplication {
    public static void main(String[] args) {
        SpringApplication.run(SyncdocBackendApplication.class, args);
    }
}