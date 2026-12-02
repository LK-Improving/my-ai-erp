package com.ainativeerp.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 模型配置在所有 profile 下都绑定，启动时校验 provider。缺 key 不阻断启动。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({AiProperties.class, ChatSettings.class})
public class AiConfiguration {
}
