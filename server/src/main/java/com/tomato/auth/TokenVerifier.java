package com.tomato.auth;

import java.util.Optional;

public interface TokenVerifier {
    Optional<AuthPrincipal> parseToken(String token);
}
