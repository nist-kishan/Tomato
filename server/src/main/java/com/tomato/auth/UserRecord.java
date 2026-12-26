package com.tomato.auth;

import java.util.UUID;

public record UserRecord(UUID id, String email, Role role, String passwordHash) {
}
