package com.ainativeerp;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * postgres profile 把 ERP 表迁进已有 PostgreSQL 的 schema erp。
 * 不和 sqlserver 同时启用，也不对 SQL Server 执行迁移。
 */
@Configuration(proxyBeanMethods = false)
@Profile("postgres")
@Import({
        DataSourceAutoConfiguration.class,
        DataSourceTransactionManagerAutoConfiguration.class,
        JdbcTemplateAutoConfiguration.class,
        FlywayAutoConfiguration.class
})
public class PostgresMigrationConfiguration {

    @Bean
    static BeanFactoryPostProcessor postgresDataSourceRequirements(Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("sqlserver"))) {
            throw new IllegalStateException("postgres profile cannot be combined with sqlserver");
        }
        requireResolved(environment, "spring.datasource.url");
        requireResolved(environment, "spring.datasource.username");
        requireResolved(environment, "spring.datasource.password");
        return beanFactory -> {
        };
    }

    /**
     * 只在一次性迁移命令里关闭进程。常规启动不设置这个属性，进程保持运行。
     */
    @Bean
    @ConditionalOnProperty(name = "erp.postgres.exit-after-migrate", havingValue = "true")
    ApplicationRunner exitAfterMigrate(ConfigurableApplicationContext context) {
        return args -> context.close();
    }

    private static void requireResolved(Environment environment, String key) {
        final String value;
        try {
            value = environment.getProperty(key);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("postgres profile requires a resolved, non-blank " + key, ex);
        }
        if (value == null || value.isBlank() || value.contains("${")) {
            throw new IllegalStateException("postgres profile requires a resolved, non-blank " + key);
        }
    }
}
