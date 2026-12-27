package com.OrderPulse.Common.Config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private Payments payments = new Payments();
    private Dispatch dispatch = new Dispatch();
    private Ai ai = new Ai();
    private RateLimit rateLimit = new RateLimit();
    private Location location = new Location();
    private Eval eval = new Eval();
    private Admin admin = new Admin();

    public Jwt getJwt() {
        return jwt;
    }

    public void setJwt(Jwt jwt) {
        this.jwt = jwt;
    }

    public Payments getPayments() {
        return payments;
    }

    public void setPayments(Payments payments) {
        this.payments = payments;
    }

    public Dispatch getDispatch() {
        return dispatch;
    }

    public void setDispatch(Dispatch dispatch) {
        this.dispatch = dispatch;
    }

    public Ai getAi() {
        return ai;
    }

    public void setAi(Ai ai) {
        this.ai = ai;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(RateLimit rateLimit) {
        this.rateLimit = rateLimit;
    }

    public Location getLocation() {
        return location;
    }

    public void setLocation(Location location) {
        this.location = location;
    }

    public Eval getEval() {
        return eval;
    }

    public void setEval(Eval eval) {
        this.eval = eval;
    }

    public Admin getAdmin() {
        return admin;
    }

    public void setAdmin(Admin admin) {
        this.admin = admin;
    }

    public static class Jwt {
        private static final int MIN_SECRET_BYTES = 32;

        private String secret;
        private String issuer = "orderpulse";
        private long accessTokenExpirationSeconds = 900;
        private long refreshTokenExpirationSeconds = 604800;

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            if (secret == null || secret.isBlank()) {
                throw new IllegalArgumentException("app.jwt.secret must not be blank");
            }
            if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
                throw new IllegalArgumentException("app.jwt.secret must be at least 32 bytes for HS256");
            }
            this.secret = secret;
        }

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public long getAccessTokenExpirationSeconds() {
            return accessTokenExpirationSeconds;
        }

        public void setAccessTokenExpirationSeconds(long accessTokenExpirationSeconds) {
            this.accessTokenExpirationSeconds = accessTokenExpirationSeconds;
        }

        public long getRefreshTokenExpirationSeconds() {
            return refreshTokenExpirationSeconds;
        }

        public void setRefreshTokenExpirationSeconds(long refreshTokenExpirationSeconds) {
            this.refreshTokenExpirationSeconds = refreshTokenExpirationSeconds;
        }
    }

    public static class Payments {
        private String webhookSecret = "";
        private long webhookToleranceSeconds = 300;

        public String getWebhookSecret() {
            return webhookSecret;
        }

        public void setWebhookSecret(String webhookSecret) {
            this.webhookSecret = webhookSecret;
        }

        public long getWebhookToleranceSeconds() {
            return webhookToleranceSeconds;
        }

        public void setWebhookToleranceSeconds(long webhookToleranceSeconds) {
            this.webhookToleranceSeconds = webhookToleranceSeconds;
        }
    }

    public static class Dispatch {
        private long offerTimeoutSeconds = 30;
        private double initialRadiusKm = 5.0;
        private double maxRadiusKm = 25.0;

        public long getOfferTimeoutSeconds() {
            return offerTimeoutSeconds;
        }

        public void setOfferTimeoutSeconds(long offerTimeoutSeconds) {
            this.offerTimeoutSeconds = offerTimeoutSeconds;
        }

        public double getInitialRadiusKm() {
            return initialRadiusKm;
        }

        public void setInitialRadiusKm(double initialRadiusKm) {
            this.initialRadiusKm = initialRadiusKm;
        }

        public double getMaxRadiusKm() {
            return maxRadiusKm;
        }

        public void setMaxRadiusKm(double maxRadiusKm) {
            this.maxRadiusKm = maxRadiusKm;
        }
    }

    public static class Ai {
        private boolean enabled;
        private String apiKey = "";
        private String model = "openai/gpt-oss-20b";
        private double temperature = 0.1;
        private long timeoutSeconds = 15;
        private int maxRetries = 1;

        public boolean isLiveEnabled() {
            return enabled
                    && apiKey != null
                    && !apiKey.isBlank()
                    && !"disabled".equalsIgnoreCase(apiKey)
                    && !"test-disabled".equalsIgnoreCase(apiKey);
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public double getTemperature() {
            return temperature;
        }

        public void setTemperature(double temperature) {
            this.temperature = temperature;
        }

        public long getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(long timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }

        public int getMaxRetries() {
            return maxRetries;
        }

        public void setMaxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
        }
    }

    public static class RateLimit {
        private boolean enabled = true;
        private int requestsPerMinute = 600;
        private int aiRequestsPerMinute = 60;
        private boolean trustProxy = false;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getRequestsPerMinute() {
            return requestsPerMinute;
        }

        public void setRequestsPerMinute(int requestsPerMinute) {
            this.requestsPerMinute = requestsPerMinute;
        }

        public int getAiRequestsPerMinute() {
            return aiRequestsPerMinute;
        }

        public void setAiRequestsPerMinute(int aiRequestsPerMinute) {
            this.aiRequestsPerMinute = aiRequestsPerMinute;
        }

        public boolean isTrustProxy() {
            return trustProxy;
        }

        public void setTrustProxy(boolean trustProxy) {
            this.trustProxy = trustProxy;
        }
    }

    public static class Location {
        private long offlineAfterSeconds = 60;
        private String redisUrl = "";

        public long getOfflineAfterSeconds() {
            return offlineAfterSeconds;
        }

        public void setOfflineAfterSeconds(long offlineAfterSeconds) {
            this.offlineAfterSeconds = offlineAfterSeconds;
        }

        public String getRedisUrl() {
            return redisUrl;
        }

        public void setRedisUrl(String redisUrl) {
            this.redisUrl = redisUrl;
        }
    }

    public static class Eval {
        private boolean enabled;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }

    public static class Admin {
        private String email = "";
        private String password = "";
        private String fullName = "System Admin";

        public String getEmail() {
            return email;
        }

        public void setEmail(String email) {
            this.email = email;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getFullName() {
            return fullName;
        }

        public void setFullName(String fullName) {
            this.fullName = fullName;
        }
    }
}
