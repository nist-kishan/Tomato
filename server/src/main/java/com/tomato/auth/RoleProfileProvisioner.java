package com.tomato.auth;

import java.util.UUID;

public interface RoleProfileProvisioner {
    Role supportedRole();

    void provision(UUID userId, ActorProfile profile, boolean allowDefaults);
}
