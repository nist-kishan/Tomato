package com.tomato.auth;

import java.util.Optional;

public interface UserReader {
    Optional<UserRecord> findByEmail(String email);

    boolean existsByEmail(String email);
}
