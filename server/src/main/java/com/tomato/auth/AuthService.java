package com.tomato.auth;

import com.tomato.common.ApiException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    private final UserReader userReader;
    private final UserWriter userWriter;
    private final PasswordEncoder passwordEncoder;
    private final TokenIssuer tokenIssuer;
    private final Map<Role, RoleProfileProvisioner> provisioners = new EnumMap<>(Role.class);

    public AuthService(
            UserReader userReader,
            UserWriter userWriter,
            PasswordEncoder passwordEncoder,
            TokenIssuer tokenIssuer,
            List<RoleProfileProvisioner> profileProvisioners) {
        this.userReader = userReader;
        this.userWriter = userWriter;
        this.passwordEncoder = passwordEncoder;
        this.tokenIssuer = tokenIssuer;
        for (RoleProfileProvisioner provisioner : profileProvisioners) {
            this.provisioners.put(provisioner.supportedRole(), provisioner);
        }
    }

    public record AuthResult(String token, UUID userId, String email, Role role) {
    }

    @Transactional
    public AuthResult register(String email, String password, Role role, ActorProfile profile) {
        if (role == Role.ADMIN) {
            throw ApiException.forbidden("ADMIN_REGISTRATION_DISABLED", "Admin accounts cannot self-register");
        }
        return createActor(email, password, role, profile, false);
    }

    @Transactional
    public AuthResult provisionEvalActor(String email, String password, Role role, ActorProfile profile) {
        String rawPassword = (password == null || password.isBlank())
                ? "eval-password-" + UUID.randomUUID()
                : password;
        return createActor(email, rawPassword, role, profile, true);
    }

    public AuthResult login(String email, String password) {
        String normalizedEmail = normalizeEmail(email);
        UserRecord user = userReader.findByEmail(normalizedEmail)
                .orElseThrow(() -> ApiException.unauthorized("INVALID_CREDENTIALS", "Invalid email or password"));
        if (!passwordEncoder.matches(password, user.passwordHash())) {
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "Invalid email or password");
        }
        String token = tokenIssuer.issueToken(user.id(), user.email(), user.role());
        return new AuthResult(token, user.id(), user.email(), user.role());
    }

    private AuthResult createActor(
            String email,
            String rawPassword,
            Role role,
            ActorProfile profile,
            boolean allowDefaults) {
        String normalizedEmail = normalizeEmail(email);
        if (userReader.existsByEmail(normalizedEmail)) {
            throw ApiException.conflict("EMAIL_EXISTS", "An account with this email already exists");
        }

        UUID userId = UUID.randomUUID();
        String hash = passwordEncoder.encode(rawPassword);
        userWriter.insertUser(userId, normalizedEmail, role, hash);

        RoleProfileProvisioner provisioner = provisioners.get(role);
        if (provisioner != null) {
            provisioner.provision(userId, profile, allowDefaults);
        }

        String token = tokenIssuer.issueToken(userId, normalizedEmail, role);
        return new AuthResult(token, userId, normalizedEmail, role);
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase();
    }
}
