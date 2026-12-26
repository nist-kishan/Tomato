package com.tomato.auth;

import java.util.UUID;

public interface TokenIssuer {
    String issueToken(UUID userId, String email, Role role);
}
