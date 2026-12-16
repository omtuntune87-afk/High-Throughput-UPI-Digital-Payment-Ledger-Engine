package com.upiengine.ledger.security;

import java.util.Collection;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;

public record SecurityUser(UUID id, String email, Collection<? extends GrantedAuthority> authorities) {
}
