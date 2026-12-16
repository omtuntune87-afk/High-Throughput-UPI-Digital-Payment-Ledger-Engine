package com.upiengine.ledger.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/probe")
public class SecretLeakProbeController {
    record Body(@NotBlank @Size(max = 3) String name) {}

    @PostMapping("/echo")
    String echo(@RequestBody @jakarta.validation.Valid Body body) {
        return body.name();
    }
}
