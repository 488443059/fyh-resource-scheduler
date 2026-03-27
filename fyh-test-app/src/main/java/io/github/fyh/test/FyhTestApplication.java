package io.github.fyh.test;

import io.github.fyh.spring.annotation.EnableFyhScheduler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableFyhScheduler
public class FyhTestApplication {

    public static void main(String[] args) {
        SpringApplication.run(FyhTestApplication.class, args);
    }
}
