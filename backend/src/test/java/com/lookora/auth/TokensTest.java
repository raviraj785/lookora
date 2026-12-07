package com.lookora.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;

class TokensTest {
    private final byte[] key = new SecureRandom().generateSeed(32);
    private final Tokens tokens = new Tokens(new SecretKeySpec(key, "HmacSHA256"));
    private final Account account = new Account("user@example.test", "Avery", "unused", Role.CUSTOMER);

    @Test
    void keepsAccessAndRefreshTokensSeparate() {
        Instant now = Instant.now();
        Instant expiration = now.plusSeconds(300);
        String access = tokens.issue(account, UUID.randomUUID(), "access", now, expiration);
        String refresh = tokens.issue(account, UUID.randomUUID(), "refresh", now, expiration);
        assertThat(tokens.decoder("access").decode(access).getClaimAsString("role")).isEqualTo("CUSTOMER");
        assertThat(tokens.readRefresh(refresh).getSubject()).isEqualTo(account.id.toString());
        assertThatThrownBy(() -> tokens.decoder("access").decode(refresh)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> tokens.readRefresh(access)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsExpiredTokensAndTokensSignedByAnotherKey() {
        Instant now = Instant.now();
        String expired = tokens.issue(account, UUID.randomUUID(), "access", now.minusSeconds(600), now.minusSeconds(120));
        assertThatThrownBy(() -> tokens.decoder("access").decode(expired)).isInstanceOf(JwtException.class);

        byte[] differentKey = new SecureRandom().generateSeed(32);
        Tokens other = new Tokens(new SecretKeySpec(differentKey, "HmacSHA256"));
        String untrusted = other.issue(account, UUID.randomUUID(), "access", now, now.plusSeconds(300));
        assertThatThrownBy(() -> tokens.decoder("access").decode(untrusted)).isInstanceOf(JwtException.class);
    }
}
