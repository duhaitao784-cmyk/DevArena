package com.devarena.integration;

import java.util.Set;
import java.util.regex.Pattern;

import com.devarena.common.exception.ApiException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("devarena.integration")
@Validated
public record IntegrationProperties(
        @NotEmpty Set<@Min(1024) @Max(65535) Integer> allowedPorts,
        @Min(100) @Max(10000) int timeoutMs) {

    private static final Pattern LOCAL = Pattern.compile("http://(?:127\\.0\\.0\\.1|localhost):([1-9][0-9]{0,4})/?",
            Pattern.CASE_INSENSITIVE);

    /** 只提取端口。通信时使用固定的 IPv4 回环地址，不解析请求中的主机名。 */
    public int parsePort(String address) {
        var match = LOCAL.matcher(address);
        if (!match.matches()) {
            throw ApiException.invalid("请填写本机应用地址，例如 http://127.0.0.1:8081");
        }
        int port = Integer.parseInt(match.group(1));
        if (!allowedPorts.contains(port)) {
            throw ApiException.invalid("该端口不在允许的学员应用端口列表中");
        }
        return port;
    }

    public static String baseUrl(int port) {
        return "http://127.0.0.1:" + port;
    }
}
