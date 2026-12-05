package com.fuzzstar.backend.common.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.fuzzstar.backend.common.properties.FuzzstarProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor(FuzzstarProperties properties) {
        String type = properties.database().type();
        DbType dbType = switch (type == null ? "" : type.toLowerCase()) {
            case "mysql" -> DbType.MYSQL;
            case "mariadb" -> DbType.MARIADB;
            default -> throw new IllegalStateException(
                    "fuzstar.database.type 仅支持 mysql 或 mariadb，当前值: " + type);
        };

        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(dbType));
        return interceptor;
    }
}
