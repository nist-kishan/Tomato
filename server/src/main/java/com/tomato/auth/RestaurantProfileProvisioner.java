package com.tomato.auth;

import com.tomato.common.ApiException;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class RestaurantProfileProvisioner implements RoleProfileProvisioner {

    private static final String DEFAULT_NAME = "Eval Restaurant";
    private static final double DEFAULT_LAT = 12.9716;
    private static final double DEFAULT_LNG = 77.5946;

    private final UserWriter userWriter;

    public RestaurantProfileProvisioner(UserWriter userWriter) {
        this.userWriter = userWriter;
    }

    @Override
    public Role supportedRole() {
        return Role.RESTAURANT;
    }

    @Override
    public void provision(UUID userId, ActorProfile profile, boolean allowDefaults) {
        String name = profile == null ? null : profile.restaurantName();
        Double lat = profile == null ? null : profile.lat();
        Double lng = profile == null ? null : profile.lng();

        boolean missing = name == null || name.isBlank() || lat == null || lng == null;
        if (missing && !allowDefaults) {
            throw ApiException.badRequest(
                    "RESTAURANT_DETAILS_REQUIRED",
                    "restaurantName, lat, and lng are required for RESTAURANT role"
            );
        }

        String finalName = (name == null || name.isBlank()) ? DEFAULT_NAME : name.trim();
        double finalLat = lat == null ? DEFAULT_LAT : lat;
        double finalLng = lng == null ? DEFAULT_LNG : lng;
        if (!Double.isFinite(finalLat) || finalLat < -90.0 || finalLat > 90.0
                || !Double.isFinite(finalLng) || finalLng < -180.0 || finalLng > 180.0) {
            throw ApiException.badRequest("INVALID_COORDINATES", "lat must be in [-90, 90] and lng in [-180, 180]");
        }
        userWriter.insertRestaurant(userId, finalName, finalLat, finalLng);
    }
}
