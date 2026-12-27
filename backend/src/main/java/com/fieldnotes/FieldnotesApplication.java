package com.fieldnotes;

import com.fieldnotes.config.FieldnotesProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(FieldnotesProperties.class)
public class FieldnotesApplication {

    public static void main(String[] args) {
        SpringApplication.run(FieldnotesApplication.class, args);
    }
}
