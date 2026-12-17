package com.fk.next.server.admin;

import io.agentscope.core.model.Model;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 模型供给(M1-F 配置即生效):按 ConfigService 当前值构造 OpenAIChatModel,
 * version 未变时复用缓存实例;配置保存后新会话 agent 自动用新模型(存量会话保持旧实例,F4 语义)。
 * Embedding 侧由 EmbeddingClient 直接读 ConfigService(每次调用取配置,无需缓存实例)。
 */
@Component
public class ModelProvider {

    private static final Logger log = LoggerFactory.getLogger(ModelProvider.class);

    private final ConfigService config;
    private volatile long seenVersion = -1;
    private volatile Model cached;

    public ModelProvider(ConfigService config) {
        this.config = config;
    }

    public Model current() {
        long v = config.version();
        Model m = cached;
        if (m != null && v == seenVersion) return m;
        synchronized (this) {
            if (cached != null && v == seenVersion) return cached;
            String url = config.get(ConfigService.K_LLM_URL);
            String key = config.get(ConfigService.K_LLM_KEY);
            String model = config.get(ConfigService.K_LLM_MODEL);
            Model built = OpenAIChatModel.builder()
                    .baseUrl(url)
                    .apiKey(key)
                    .modelName(model)
                    .stream(true)
                    .build();
            cached = built;
            seenVersion = v;
            log.info("[model-provider] model rebuilt: {} @ {} (v{})", model, url, v);
            return built;
        }
    }
}
