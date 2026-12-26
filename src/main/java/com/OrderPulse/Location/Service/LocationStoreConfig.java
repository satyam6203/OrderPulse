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

@Configuration
@Slf4j
public class LocationStoreConfig {

    @Bean
    public LocationStore locationStore(AppProperties appProperties) {
        long offlineAfterSeconds = appProperties.getLocation().getOfflineAfterSeconds();
        String redisUrl = appProperties.getLocation().getRedisUrl();

        if (redisUrl != null && !redisUrl.isBlank()) {
            URI uri = URI.create(redisUrl.trim());
            RedisStandaloneConfiguration standalone = new RedisStandaloneConfiguration();
            standalone.setHostName(uri.getHost());
            standalone.setPort(uri.getPort() > 0 ? uri.getPort() : 6379);
            if (uri.getUserInfo() != null && !uri.getUserInfo().isBlank()) {
                String[] parts = uri.getUserInfo().split(":", 2);
                if (parts.length == 2) {
                    if (!parts[0].isEmpty()) {
                        standalone.setUsername(parts[0]);
                    }
                    standalone.setPassword(parts[1]);
                } else {
                    standalone.setPassword(parts[0]);
                }
            }
            if (uri.getPath() != null && uri.getPath().length() > 1) {
                try {
                    standalone.setDatabase(Integer.parseInt(uri.getPath().substring(1)));
                } catch (NumberFormatException ignored) {
                    // Use default DB 0
                }
            }

            LettuceClientConfiguration.LettuceClientConfigurationBuilder clientBuilder =
                    LettuceClientConfiguration.builder();
            if ("rediss".equalsIgnoreCase(uri.getScheme())) {
                clientBuilder.useSsl();
            }

            LettuceConnectionFactory factory = new LettuceConnectionFactory(standalone, clientBuilder.build());
            factory.afterPropertiesSet();
            StringRedisTemplate template = new StringRedisTemplate(factory);
            template.afterPropertiesSet();

            log.info("Using RedisGeoLocationStore for rider locations (TTL={}s)", offlineAfterSeconds);
            return new RedisGeoLocationStore(template, offlineAfterSeconds);
        }

        log.info("REDIS_URL not set; using InMemoryLocationStore for rider locations (offline={}s)", offlineAfterSeconds);
        return new InMemoryLocationStore(offlineAfterSeconds);
    }
}
