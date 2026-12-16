package com.upiengine.ledger.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.upiengine.ledger.auth.service.TokenHashService;
import org.junit.jupiter.api.Test;

class TokenHashServiceTest {

    private final TokenHashService service = new TokenHashService();

    @Test
    void generatesOpaqueTokenAndStableHash() {
        String token = service.newOpaqueToken();
        assertThat(token).hasSizeGreaterThan(40);
        assertThat(service.sha256Hex(token)).hasSize(64).isEqualTo(service.sha256Hex(token));
        assertThat(service.sha256Hex(token)).isNotEqualTo(token);
    }

    @Test
    void differentTokensHaveDifferentHashes() {
        String a = service.newOpaqueToken();
        String b = service.newOpaqueToken();
        assertThat(a).isNotEqualTo(b);
        assertThat(service.sha256Hex(a)).isNotEqualTo(service.sha256Hex(b));
    }
}
