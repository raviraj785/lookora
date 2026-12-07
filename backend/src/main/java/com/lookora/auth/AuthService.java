package com.lookora.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class AuthService {
    record Profile(UUID id, String email, String displayName, Role role) {}
    record Session(String accessToken, String refreshToken, long expiresIn, Profile profile) {}
    private record Refresh(UUID id, UUID accountId) {}

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final Tokens tokens;
    private final JdbcTemplate sql;
    private final String missingAccountHash;

    AuthService(AccountRepository accounts, PasswordEncoder passwords, Tokens tokens, JdbcTemplate sql) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.tokens = tokens;
        this.sql = sql;
        missingAccountHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public Session register(AuthController.Registration request) {
        Role role = request.role() == null ? Role.CUSTOMER : request.role();
        if (role == Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select customer or salon owner");
        }
        validatePasswordBytes(request.password());
        String email = normalizeEmail(request.email());
        Account account;
        try {
            account = accounts.saveAndFlush(new Account(email, request.displayName().strip(),
                    passwords.encode(request.password()), role));
        } catch (DataIntegrityViolationException ex) {
            if (ex.getMostSpecificCause() instanceof java.sql.SQLException cause && "23505".equals(cause.getSQLState())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
            }
            throw ex;
        }
        return issue(account);
    }

    @Transactional
    public Session login(AuthController.Credentials request) {
        validatePasswordBytes(request.password());
        Account account = accounts.findByEmail(normalizeEmail(request.email())).orElse(null);
        boolean matches = passwords.matches(request.password(), account == null ? missingAccountHash : account.passwordHash);
        if (!matches || account == null || !account.enabled) {
            throw unauthorized();
        }
        return issue(account);
    }

    @Transactional
    public Session refresh(String token) {
        Refresh refresh = read(token);
        if (revoke(refresh, token) != 1) {
            throw unauthorized();
        }
        return issue(enabledAccount(refresh.accountId()));
    }

    @Transactional
    public void logout(String token) {
        revoke(read(token), token);
    }

    @Transactional(readOnly = true)
    public Profile profile(UUID accountId) {
        return profile(enabledAccount(accountId));
    }

    @Transactional
    public Profile updateProfile(UUID accountId, String name) {
        Account account = enabledAccount(accountId);
        account.displayName = name.strip();
        return profile(account);
    }

    private Session issue(Account account) {
        UUID refreshId = UUID.randomUUID();
        Instant now = Instant.now();
        Instant expires = now.plus(Tokens.REFRESH_LIFETIME);
        String refresh = tokens.issue(account, refreshId, "refresh", now, expires);
        String access = tokens.issue(account, UUID.randomUUID(), "access", now, now.plus(Tokens.ACCESS_LIFETIME));
        sql.update("INSERT INTO refresh_tokens(id, user_id, token_hash, expires_at) VALUES (?, ?, ?, ?)",
                refreshId, account.id, digest(refresh), Timestamp.from(expires));
        return new Session(access, refresh, Tokens.ACCESS_LIFETIME.toSeconds(), profile(account));
    }

    private int revoke(Refresh refresh, String token) {
        return sql.update("""
                UPDATE refresh_tokens SET revoked_at = now()
                WHERE id = ? AND user_id = ? AND token_hash = ? AND revoked_at IS NULL AND expires_at > now()
                """, refresh.id(), refresh.accountId(), digest(token));
    }

    private Refresh read(String token) {
        try {
            var jwt = tokens.readRefresh(token);
            return new Refresh(UUID.fromString(jwt.getId()), UUID.fromString(jwt.getSubject()));
        } catch (JwtException | IllegalArgumentException ex) {
            throw unauthorized();
        }
    }

    private Account enabledAccount(UUID accountId) {
        return accounts.findById(accountId).filter(account -> account.enabled).orElseThrow(AuthService::unauthorized);
    }

    private static Profile profile(Account account) {
        return new Profile(account.id, account.email, account.displayName, account.role);
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials or session");
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static void validatePasswordBytes(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password exceeds 72 UTF-8 bytes");
        }
    }

    private static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
