package com.OrderPulse.Location.Service;

import com.OrderPulse.Common.Config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

@Configuration
@Slf4j
public class LocationStoreConfig {

    @Bean
    public LocationStore locationStore(AppProperties appProperties) {
        long offlineAfterSeconds = appProperties.getLocation().getOfflineAfterSeconds();
        String redisUrl = appProperties.getLocation().getRedisUrl();

        if (redisUrl != null && !redisUrl.isBlank()) {
            ParsedRedisUri parsed = parseRedisUri(redisUrl);
            LettuceClientConfiguration.LettuceClientConfigurationBuilder clientBuilder =
                    LettuceClientConfiguration.builder();
            if (parsed.useSsl()) {
                clientBuilder.useSsl();
            }

            LettuceConnectionFactory factory = new LettuceConnectionFactory(parsed.standalone(), clientBuilder.build());
            factory.afterPropertiesSet();
            StringRedisTemplate template = new StringRedisTemplate(factory);
            template.afterPropertiesSet();

            log.info("Using RedisGeoLocationStore for rider locations (ssl={}, TTL={}s)",
                    parsed.useSsl(), offlineAfterSeconds);
            return new RedisGeoLocationStore(template, offlineAfterSeconds);
        }

        log.info("REDIS_URL not set; using InMemoryLocationStore for rider locations (offline={}s)", offlineAfterSeconds);
        return new InMemoryLocationStore(offlineAfterSeconds);
    }

    static ParsedRedisUri parseRedisUri(String redisUrl) {
        URI uri = URI.create(redisUrl.trim());
        String scheme = uri.getScheme();
        if (!"redis".equalsIgnoreCase(scheme) && !"rediss".equalsIgnoreCase(scheme)) {
            throw new IllegalArgumentException("REDIS_URL must start with redis:// or rediss://");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("REDIS_URL must include a hostname");
        }

        RedisStandaloneConfiguration standalone = new RedisStandaloneConfiguration();
        standalone.setHostName(uri.getHost());
        standalone.setPort(uri.getPort() > 0 ? uri.getPort() : 6379);

        String rawUserInfo = uri.getRawUserInfo();
        if (rawUserInfo != null && !rawUserInfo.isBlank()) {
            String[] parts = rawUserInfo.split(":", 2);
            if (parts.length == 2) {
                if (!parts[0].isEmpty()) {
                    standalone.setUsername(URLDecoder.decode(parts[0], StandardCharsets.UTF_8));
                }
                if (!parts[1].isEmpty()) {
                    standalone.setPassword(URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
                }
            } else {
                standalone.setPassword(URLDecoder.decode(parts[0], StandardCharsets.UTF_8));
            }
        }

        if (uri.getPath() != null && uri.getPath().length() > 1) {
            try {
                standalone.setDatabase(Integer.parseInt(uri.getPath().substring(1)));
            } catch (NumberFormatException ignored) {
                // Use default DB 0
            }
        }

        return new ParsedRedisUri(standalone, "rediss".equalsIgnoreCase(scheme));
    }

    record ParsedRedisUri(RedisStandaloneConfiguration standalone, boolean useSsl) {
    }
}
