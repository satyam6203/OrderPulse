package com.OrderPulse.Location.Service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocationStoreConfigTest {

    @Test
    void parsesRedissWithEmptyUsernameAndPassword() {
        LocationStoreConfig.ParsedRedisUri parsed =
                LocationStoreConfig.parseRedisUri("rediss://:mySecretKey@redis.example.com:6380");

        assertThat(parsed.useSsl()).isTrue();
        assertThat(parsed.standalone().getHostName()).isEqualTo("redis.example.com");
        assertThat(parsed.standalone().getPort()).isEqualTo(6380);
        assertThat(parsed.standalone().getUsername()).isNull();
        assertThat(new String(parsed.standalone().getPassword().get())).isEqualTo("mySecretKey");
        assertThat(parsed.standalone().getDatabase()).isEqualTo(0);
    }

    @Test
    void decodesUrlEncodedUsernamePasswordAndDatabaseIndex() {
        LocationStoreConfig.ParsedRedisUri parsed =
                LocationStoreConfig.parseRedisUri("rediss://default:p%40ss%2Bword@upstash.example.com:6379/2");

        assertThat(parsed.useSsl()).isTrue();
        assertThat(parsed.standalone().getUsername()).isEqualTo("default");
        assertThat(new String(parsed.standalone().getPassword().get())).isEqualTo("p@ss+word");
        assertThat(parsed.standalone().getDatabase()).isEqualTo(2);
    }

    @Test
    void parsesPlainRedisWithDefaultPortAndNoAuth() {
        LocationStoreConfig.ParsedRedisUri parsed =
                LocationStoreConfig.parseRedisUri("redis://localhost");

        assertThat(parsed.useSsl()).isFalse();
        assertThat(parsed.standalone().getHostName()).isEqualTo("localhost");
        assertThat(parsed.standalone().getPort()).isEqualTo(6379);
        assertThat(parsed.standalone().getPassword().isPresent()).isFalse();
    }

    @Test
    void rejectsUnsupportedSchemeOrMissingHost() {
        assertThatThrownBy(() -> LocationStoreConfig.parseRedisUri("http://localhost:6379"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LocationStoreConfig.parseRedisUri("rediss://:key@:6380"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
