package com.OrderPulse.Ai.Config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
@Slf4j
public class AiConfig {

    @Bean(name = "aiExecutor")
    public Executor aiExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(6);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("ai-analysis-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }

    /**
     * Avoids @ConditionalOnBean ordering traps in user @Configuration classes so
     * ChatClient is always wired whenever Spring AI auto-configures a ChatModel or Builder.
     */
    @Bean
    public ChatClient orderPulseChatClient(
            ObjectProvider<ChatClient.Builder> builderProvider,
            ObjectProvider<ChatModel> chatModelProvider
    ) {
        ChatClient.Builder builder = builderProvider.getIfAvailable();
        if (builder != null) {
            log.info("Initialized Spring AI ChatClient from auto-configured ChatClient.Builder");
            return builder.build();
        }
        ChatModel chatModel = chatModelProvider.getIfAvailable();
        if (chatModel != null) {
            log.info("Initialized Spring AI ChatClient from ChatModel ({})", chatModel.getClass().getSimpleName());
            return ChatClient.create(chatModel);
        }
        log.warn("No Spring AI ChatClient.Builder or ChatModel bean found; AI will use grounded fallback");
        return null;
    }
}
