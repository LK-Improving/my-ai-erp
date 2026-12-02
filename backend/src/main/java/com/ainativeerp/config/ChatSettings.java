package com.ainativeerp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 聊天的行为开关。默认要求认证；allowAnonymousDev 仅供本地联调，未认证请求回退 demo-user / demo-tenant。
 */
@ConfigurationProperties(prefix = "erp.chat")
public class ChatSettings {

    private boolean allowAnonymousDev = false;

    public boolean isAllowAnonymousDev() {
        return allowAnonymousDev;
    }

    public void setAllowAnonymousDev(boolean allowAnonymousDev) {
        this.allowAnonymousDev = allowAnonymousDev;
    }
}
