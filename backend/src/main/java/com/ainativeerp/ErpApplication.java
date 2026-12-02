package com.ainativeerp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.autoconfigure.sql.init.SqlInitializationAutoConfiguration;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@SpringBootApplication(exclude = {
        DataSourceAutoConfiguration.class,
        DataSourceTransactionManagerAutoConfiguration.class,
        JdbcTemplateAutoConfiguration.class,
        SqlInitializationAutoConfiguration.class,
        FlywayAutoConfiguration.class,
        UserDetailsServiceAutoConfiguration.class
})
public class ErpApplication {

    public static void main(String[] args) {
        SpringApplication.run(ErpApplication.class, args);
    }

    /**
     * sqlserver profile 才导入 Spring Boot 标准 JDBC 自动配置。SQL 初始化和 Flyway 保持排除，避免对 SQL Server 执行脚本或建表。
     * 最终生效的地址、用户名和口令在数据源创建前校验，环境变量覆盖也算数。
     */
    @Configuration(proxyBeanMethods = false)
    @Profile("sqlserver")
    @Import({
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class
    })
    static class SqlServerDataSourceConfiguration {

        @Bean
        static BeanFactoryPostProcessor sqlServerDataSourceRequirements(Environment environment) {
            requireResolved(environment, "spring.datasource.url");
            requireResolved(environment, "spring.datasource.username");
            requireResolved(environment, "spring.datasource.password");
            return beanFactory -> {
            };
        }

        private static void requireResolved(Environment environment, String key) {
            final String value;
            try {
                value = environment.getProperty(key);
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("sqlserver profile requires a resolved, non-blank " + key, ex);
            }
            if (value == null || value.isBlank() || value.contains("${")) {
                throw new IllegalStateException("sqlserver profile requires a resolved, non-blank " + key);
            }
        }
    }
}
