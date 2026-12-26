package com.tomato.auth;

import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class RiderProfileProvisioner implements RoleProfileProvisioner {

    private static final int DEFAULT_CAPACITY = 1;
    private final UserWriter userWriter;

    public RiderProfileProvisioner(UserWriter userWriter) {
        this.userWriter = userWriter;
    }

    @Override
    public Role supportedRole() {
        return Role.RIDER;
    }

    @Override
    public void provision(UUID userId, ActorProfile profile, boolean allowDefaults) {
        int capacity = (profile == null || profile.capacity() == null) ? DEFAULT_CAPACITY : profile.capacity();
        userWriter.insertRider(userId, capacity);
    }
}
