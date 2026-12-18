package com.chronicle.tavern;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@MapperScan("com.chronicle.tavern.mapper")
@ConfigurationPropertiesScan
public class ChronicleTavernApplication {

    public static void main(String[] args) {
        SpringApplication.run(ChronicleTavernApplication.class, args);
    }
}
