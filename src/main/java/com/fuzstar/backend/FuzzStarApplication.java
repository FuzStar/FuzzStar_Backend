package com.fuzstar.backend;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@MapperScan({"com.fuzstar.backend.**.mapper", "com.fuzstar.backend.common.outbox"})
public class FuzzStarApplication {

    public static void main(String[] args) {
        SpringApplication.run(FuzzStarApplication.class, args);
    }
}
