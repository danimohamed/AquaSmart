package com.aquasmart.auth;

import com.aquasmart.common.config.SharedWebConfig;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.*;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.List;

@RestController
public class LoginController {
    private final DaoAuthenticationProvider accounts;
    private final JwtEncoder encoder;

    public LoginController(UserDetailsService users, PasswordEncoder passwords,
                           @Value("${AQUASMART_JWT_SECRET}") String key) {
        accounts = new DaoAuthenticationProvider(users);
        accounts.setPasswordEncoder(passwords);
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(SharedWebConfig.jwtKey(key)));
    }

    record Login(String username, String password) {}
    record Session(String token, String username, List<String> roles, long expiresAt) {}

    @PostMapping("/api/auth/login")
    ResponseEntity<Session> login(@RequestBody Login input) {
        if (input.username() == null || input.password() == null || input.password().isBlank())
            return ResponseEntity.status(401).build();
        try {
            var user = accounts.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                    input.username(), input.password()));
            var roles = user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
            Instant now = Instant.now(), end = now.plusSeconds(3600);
            var claims = JwtClaimsSet.builder().issuer("aquasmart-auth").subject(user.getName())
                    .issuedAt(now).expiresAt(end).claim("roles", roles).build();
            var header = JwsHeader.with(MacAlgorithm.HS256).build();
            var jwt = encoder.encode(JwtEncoderParameters.from(header, claims));
            return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                    .body(new Session(jwt.getTokenValue(), user.getName(), roles, end.toEpochMilli()));
        } catch (AuthenticationException e) {
            return ResponseEntity.status(401).build();
        }
    }
}
