package com.lookora.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AuthRateLimitTest {
    @Test
    void limitsRequestsByRemoteAddressAndEndpoint() throws Exception {
        var filter = new AuthRateLimit();
        for (int attempt = 0; attempt < 20; attempt++) {
            assertThat(request(filter, "/api/auth/login", "192.0.2.10").getStatus()).isEqualTo(200);
        }
        var limited = request(filter, "/api/auth/login", "192.0.2.10");
        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader("Retry-After")).isEqualTo("60");
        assertThat(request(filter, "/api/auth/refresh", "192.0.2.10").getStatus()).isEqualTo(200);
        assertThat(request(filter, "/api/auth/login", "192.0.2.11").getStatus()).isEqualTo(200);
    }

    private MockHttpServletResponse request(AuthRateLimit filter, String path, String remote) throws Exception {
        var request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr(remote);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
