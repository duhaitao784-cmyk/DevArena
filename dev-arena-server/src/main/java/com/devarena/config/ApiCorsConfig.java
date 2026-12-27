package com.devarena.config;

import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import com.devarena.common.response.ApiError;
import com.devarena.execution.ExecutionMonitor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
class ApiCorsConfig {

    @Bean
    FilterRegistrationBean<CorsFilter> apiCorsFilter(
            @Value("${devarena.cors.allowed-origins}") String origins, ObjectMapper json) {
        var policy = new CorsConfiguration();
        policy.setAllowedOrigins(allowedOrigins(origins));
        policy.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        policy.setAllowedHeaders(List.of(HttpHeaders.CONTENT_TYPE, HttpHeaders.ACCEPT));
        policy.setExposedHeaders(List.of("X-Session-Id", "X-Project-Id", ExecutionMonitor.HEADER, "X-Report-Id",
                HttpHeaders.LOCATION, HttpHeaders.CONTENT_DISPOSITION, HttpHeaders.ALLOW,
                HttpHeaders.ACCEPT, HttpHeaders.ACCEPT_PATCH));
        policy.setAllowCredentials(false);
        policy.setMaxAge(600L);

        // 在 MVC 匹配路径和方法前执行，让受信任的前端也能读到 404、405、406 等错误。
        var filter = new CorsFilter(request -> policy);
        filter.setCorsProcessor(new ApiCorsProcessor(json));
        var registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/api/v1/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    static List<String> allowedOrigins(String origins) {
        if (origins.isBlank()) {
            return List.of();
        }
        return Arrays.stream(origins.split(",", -1)).map(String::strip)
                .map(ApiCorsConfig::origin).distinct().toList();
    }

    private static String origin(String value) {
        var uri = URI.create(value);
        boolean http = "http".equalsIgnoreCase(uri.getScheme());
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        int port = uri.getPort();
        if ((!http && !https) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawAuthority().endsWith(":") || port == 0 || port > 65535
                || (!uri.getRawPath().isEmpty() && !uri.getRawPath().equals("/"))
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("DEVARENA_CORS_ALLOWED_ORIGINS 只允许明确的 HTTP(S) 来源");
        }
        boolean defaultPort = port == -1 || port == (http ? 80 : 443);
        return (http ? "http://" : "https://") + uri.getHost().toLowerCase(Locale.ROOT)
                + (defaultPort ? "" : ":" + port);
    }

    private static final class ApiCorsProcessor extends DefaultCorsProcessor {

        private final byte[] rejected;

        ApiCorsProcessor(ObjectMapper json) {
            rejected = json.writeValueAsBytes(new ApiError("CORS_REJECTED", "该跨域请求未获允许"));
        }

        @Override
        protected List<String> checkHeaders(CorsConfiguration config, List<String> requestHeaders) {
            // 预检只通过部分请求头时，直接拒绝整个预检。
            var allowed = super.checkHeaders(config, requestHeaders);
            return allowed != null && allowed.size() == requestHeaders.size() ? allowed : null;
        }

        @Override
        protected void rejectRequest(ServerHttpResponse response) throws IOException {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            response.getBody().write(rejected);
            response.flush();
        }
    }
}
