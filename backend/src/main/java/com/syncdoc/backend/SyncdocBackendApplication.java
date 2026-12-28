package com.syncdoc.backend;

import com.syncdoc.backend.config.PdfExportProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(PdfExportProperties.class)
public class SyncdocBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(SyncdocBackendApplication.class, args);
    }
}
