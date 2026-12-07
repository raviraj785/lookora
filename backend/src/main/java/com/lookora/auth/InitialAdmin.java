package com.lookora.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class InitialAdmin implements ApplicationRunner {
    private final String email;
    private final String password;
    private final JdbcTemplate sql;
    private final PasswordEncoder passwords;

    InitialAdmin(@Value("${LOOKORA_ADMIN_EMAIL:}") String email, @Value("${LOOKORA_ADMIN_PASSWORD:}") String password,
            JdbcTemplate sql, PasswordEncoder passwords) {
        this.email = email.strip().toLowerCase(Locale.ROOT);
        this.password = password;
        this.sql = sql;
        this.passwords = passwords;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isEmpty() && password.isEmpty()) {
            return;
        }
        if (!email.matches("[^\\s@]+@[^\\s@]+") || email.length() > 254 || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72 || password.isBlank()) {
            throw new IllegalStateException("Set a valid LOOKORA_ADMIN_EMAIL and a LOOKORA_ADMIN_PASSWORD of 12 to 72 UTF-8 bytes");
        }
        sql.update("""
                INSERT INTO users(role_code, email, display_name, password_hash) VALUES ('ADMIN', ?, 'Lookora Administrator', ?)
                ON CONFLICT (email) DO NOTHING
                """, email, passwords.encode(password));
        if (!"ADMIN".equals(sql.queryForObject("SELECT role_code FROM users WHERE email = ?", String.class, email))) {
            throw new IllegalStateException("The initial admin email is already registered to a non-admin account");
        }
    }
}
