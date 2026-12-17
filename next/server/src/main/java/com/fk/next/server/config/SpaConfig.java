package com.fk.next.server.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;

/**
 * SPA 路由 fallback：/qa、/editor 等前端深链接刷新时返回 index.html（前端路由接管）。
 * 实现：静态资源解析失败时回落 index.html（ResourceChain 的 PathResourceResolver 惯用法）。
 * /api、/mcp、/agui 不走此 handler（它们有自己的控制器），真实 404 语义不变。
 */
@Configuration
public class SpaConfig implements WebMvcConfigurer {

    private static final String[] SPA_EXCLUDE = { "/api/", "/mcp", "/agui" };

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**")
                .addResourceLocations(new ClassPathResource("/static/"))
                .resourceChain(true)
                .addResolver(new PathResourceResolver() {
                    @Override
                    protected Resource getResource(String resourcePath, Resource location) throws IOException {
                        Resource res = super.getResource(resourcePath, location);
                        if (res != null || isExcluded(resourcePath)) return res;
                        // 无扩展名的路径 → SPA fallback；有扩展名（不存在资源）保持 404
                        if (resourcePath.contains(".")) return null;
                        return new ClassPathResource("/static/index.html");
                    }
                });
    }

    private boolean isExcluded(String path) {
        for (String p : SPA_EXCLUDE) {
            if (path.startsWith(p.replace("/", "")) || path.equals(p)) return true;
        }
        return path.startsWith("api/") || path.equals("mcp") || path.startsWith("mcp/")
                || path.startsWith("agui") || path.startsWith("actuator");
    }
}
