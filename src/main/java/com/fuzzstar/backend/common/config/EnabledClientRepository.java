package com.fuzzstar.backend.common.config;

import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

import java.util.Objects;

/**
 * 客户端仓库包装层：在 client_settings 里登记自定义键 {@code fuzstar.enabled}，
 * 显式为 false 的客户端在授权端点与令牌端点均按"客户端不存在"处理
 * （findByClientId / findById 返回 null，SAS 会返回 invalid_client）。
 * 管理侧读写走 ClientService 直连数据库，不受本包装影响。
 */
public class EnabledClientRepository implements RegisteredClientRepository {

    /** client_settings 中控制客户端启停的自定义键 */
    public static final String SETTING_ENABLED = "fuzstar.enabled";

    private final RegisteredClientRepository delegate;

    public EnabledClientRepository(RegisteredClientRepository delegate) {
        this.delegate = Objects.requireNonNull(delegate);
    }

    @Override
    public void save(RegisteredClient registeredClient) {
        delegate.save(registeredClient);
    }

    @Override
    public RegisteredClient findById(String id) {
        return filter(delegate.findById(id));
    }

    @Override
    public RegisteredClient findByClientId(String clientId) {
        return filter(delegate.findByClientId(clientId));
    }

    private RegisteredClient filter(RegisteredClient client) {
        if (client == null) {
            return null;
        }
        Object enabled = client.getClientSettings().getSetting(SETTING_ENABLED);
        return Boolean.FALSE.equals(enabled) ? null : client;
    }
}
