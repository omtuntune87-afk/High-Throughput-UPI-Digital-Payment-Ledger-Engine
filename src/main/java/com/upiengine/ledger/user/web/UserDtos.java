package com.upiengine.ledger.user.web;

import java.util.List;
import java.util.UUID;

public final class UserDtos {
    private UserDtos() {}

    public record UserResponse(UUID id, String email, String status, List<String> roles) {}
}
