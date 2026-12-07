package com.lookora;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@OpenAPIDefinition(info = @Info(title = "Lookora API", version = "v1"))
public class LookoraApplication {
    public static void main(String[] args) {
        SpringApplication.run(LookoraApplication.class, args);
    }
}
