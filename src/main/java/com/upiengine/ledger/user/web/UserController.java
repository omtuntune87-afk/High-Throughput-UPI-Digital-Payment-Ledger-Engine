package com.upiengine.ledger.user.web;

import java.util.List;

import com.upiengine.ledger.user.web.UserDtos.UserResponse;
import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.security.SecurityUser;
import com.upiengine.ledger.user.repo.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class UserController {

    private final UserRepository users;

    public UserController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/me")
    public UserResponse me(Authentication authentication) {
        SecurityUser principal = (SecurityUser) authentication.getPrincipal();
        var user = users.findById(principal.id())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
        List<String> roles = users.findRoleNames(user.id());
        return new UserResponse(user.id(), user.email(), user.status().name(), roles);
    }
}
