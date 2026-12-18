package com.upiengine.ledger.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.userdetails.UserDetailsService;

/**
 * Guards the removal of Boot's generated in-memory security user.
 * The generated user logs a random password at startup, so the application
 * excludes UserDetailsServiceAutoConfiguration.
 */
class DefaultSecurityUserDisabledIT extends PostgresIntegrationTest {

    @Autowired
    ApplicationContext context;

    @Test
    void contextHasNoDefaultSpringSecurityUser() {
        assertThat(context.getBeanNamesForType(UserDetailsService.class))
                .as("no UserDetailsService bean means Boot cannot create/log a generated user")
                .isEmpty();
        assertThat(context.containsBean("inMemoryUserDetailsManager")).isFalse();
    }
}
