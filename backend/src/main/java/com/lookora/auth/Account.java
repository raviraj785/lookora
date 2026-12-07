package com.lookora.auth;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicUpdate
@Table(name = "users")
class Account {
    @Id UUID id;
    @Column(length = 254) String email;
    @Column(name = "display_name", length = 100) String displayName;
    @Column(name = "password_hash", length = 60) String passwordHash;
    @Enumerated(EnumType.STRING)
    @Column(name = "role_code", length = 20) Role role;
    boolean enabled;

    protected Account() {}

    Account(String email, String displayName, String passwordHash, Role role) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.role = role;
        this.enabled = true;
    }
}
