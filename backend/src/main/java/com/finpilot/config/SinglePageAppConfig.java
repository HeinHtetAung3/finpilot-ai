package com.finpilot.config;

import java.io.IOException;
import java.time.Duration;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serves the built React app from {@code classpath:/static/} (the Docker image puts it there; locally the folder is
 * empty and Vite serves the app), so the app and {@code /api} share one origin (security-design §4, Phase 11).
 *
 * <ul>
 *   <li>{@code /assets/**}: Vite's content-hashed files, cached for a year.</li>
 *   <li>Any other existing file ({@code /favicon.svg}, …): served, revalidated on every use.</li>
 *   <li>A path without a file extension that is not a file ({@code /app/invoices/…}): {@code index.html}, so client
 *       routes survive a reload. Never for {@code /api/**} or {@code /actuator/**}, which keep their JSON 404.</li>
 * </ul>
 */
@Configuration
public class SinglePageAppConfig implements WebMvcConfigurer {

    static final String INDEX = "index.html";

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**")
                .addResourceLocations("classpath:/static/assets/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/")
                .setCacheControl(CacheControl.noCache())
                .resourceChain(true)
                .addResolver(new AppRouteResolver());
    }

    /** Files as they are; client routes as {@code index.html}; nothing under the API. */
    static final class AppRouteResolver extends PathResourceResolver {

        @Override
        protected Resource getResource(String path, Resource location) throws IOException {
            if (isServerPath(path)) {
                return null;
            }
            if (!path.isEmpty()) {
                Resource file = location.createRelative(path);
                if (file.exists() && file.isReadable()) {
                    return file;
                }
                // A missing file (a stale asset, a typo like /favicon.ico) is a real 404, not the app.
                if (path.substring(path.lastIndexOf('/') + 1).contains(".")) {
                    return null;
                }
            }
            Resource index = location.createRelative(INDEX);
            return index.exists() && index.isReadable() ? index : null;
        }

        static boolean isServerPath(String path) {
            return path.equals("api") || path.startsWith("api/") || path.equals("actuator")
                    || path.startsWith("actuator/");
        }
    }
}
