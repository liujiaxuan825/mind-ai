package com.liu.file;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 *
 *
 */
@SpringBootApplication(scanBasePackages = {"com.liu.file", "com.liu.common"},
    exclude = {MybatisPlusAutoConfiguration.class})
@MapperScan("com.liu.file.mapper")
@EnableDiscoveryClient
@EnableFeignClients
@EnableScheduling
public class FileApplication {
    public static void main(String[] args) {
        SpringApplication.run(FileApplication.class, args);
    }
}