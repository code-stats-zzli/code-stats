package com.omni.framework.ext.zprobe.auth;

import java.util.ArrayList;
import java.util.List;

/** 认证提取器注册表：一个 serviceType 对应一个提取器。 */
public final class AuthExtractorRegistry {

    private final List<AuthExtractor> extractors = new ArrayList<>();

    public AuthExtractorRegistry() {
        register(new AuthExtractors.RedisAuthExtractor());
        register(new AuthExtractors.MysqlAuthExtractor());
        register(new AuthExtractors.PostgresAuthExtractor());
        register(new AuthExtractors.MongoAuthExtractor());
        register(new AuthExtractors.SshAuthExtractor());
        register(new AuthExtractors.MemcachedAuthExtractor());
        register(new SemiAuthExtractors.LdapAuthExtractor());
        register(new SemiAuthExtractors.SmtpAuthExtractor());
        register(new SemiAuthExtractors.ImapAuthExtractor());
        register(new SemiAuthExtractors.Pop3AuthExtractor());
        register(new SemiAuthExtractors.FtpAuthExtractor());
        register(new SemiAuthExtractors.TelnetAuthExtractor());
        register(new MessageAuthExtractors.RabbitMqAuthExtractor());
        register(new MessageAuthExtractors.KafkaAuthExtractor());
        register(new MessageAuthExtractors.MqttAuthExtractor());
        register(new MessageAuthExtractors.ElasticsearchAuthExtractor());
    }

    public void register(AuthExtractor extractor) {
        extractors.add(extractor);
    }

    public AuthExtractor find(String serviceType) {
        if (serviceType == null) {
            return null;
        }
        return extractors.stream()
                .filter(e -> e.protocols().contains(serviceType.toLowerCase()))
                .findFirst().orElse(null);
    }
}
