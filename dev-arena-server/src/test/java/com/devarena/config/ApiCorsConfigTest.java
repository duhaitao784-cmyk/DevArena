package com.devarena.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class ApiCorsConfigTest {

    @Test
    void usesExplicitBrowserOriginsAndAllowsDisablingCors() {
        assertThat(ApiCorsConfig.allowedOrigins("  ")).isEmpty();
        assertThat(ApiCorsConfig.allowedOrigins(
                " HTTPS://Dev.Example:443/, http://127.0.0.1:80,https://dev.example,http://[::1]:5173 "))
                .containsExactly("https://dev.example", "http://127.0.0.1", "http://[::1]:5173");
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "null", "localhost:5173", "https://*.example.org", "file:///index.html",
            "http://localhost:", "https://host:0", "https://host:65536", "https://user@host", "http://host/path",
            "http://host?q=1", "http://host#fragment", "http://host,", "http://localhost:5173, *"})
    void rejectsAmbiguousOrInvalidConfiguration(String configuration) {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiCorsConfig.allowedOrigins(configuration));
    }
}
