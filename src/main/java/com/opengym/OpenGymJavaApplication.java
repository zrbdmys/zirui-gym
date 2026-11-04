package com.opengym;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * openGym 纯 Java 全栈版启动主类
 * 架构：Spring Boot + Thymeleaf + 运动科学领域引擎 + 嵌入式 H2 数据库
 */
@SpringBootApplication
public class OpenGymJavaApplication {

    public static void main(String[] args) {
        SpringApplication.run(OpenGymJavaApplication.class, args);
    }
}
