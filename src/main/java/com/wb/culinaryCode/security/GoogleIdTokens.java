package com.wb.culinaryCode.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

/**
 * Checks a Google ID token from the Android app's "Sign in with Google": signed by Google,
 * unexpired, and issued for this app's Google client (the same one the web sign-in uses).
 * Anything else is a 401, so a token minted for some other app can't sign anyone in here.
 */
@Component
public class GoogleIdTokens {

    private static final String GOOGLE_KEYS = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> GOOGLE_ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private final JwtDecoder decoder;

    @Autowired
    public GoogleIdTokens(@Value("${spring.security.oauth2.client.registration.google.client-id}") String clientId) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(GOOGLE_KEYS).build();
        decoder.setJwtValidator(validator(clientId));
        this.decoder = decoder;
    }

    /** Expiry and not-before, Google as issuer, and this app's client among the audiences. */
    static OAuth2TokenValidator<Jwt> validator(String clientId) {
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(),
                new JwtClaimValidator<String>(JwtClaimNames.ISS, GOOGLE_ISSUERS::contains),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, aud -> aud != null && aud.contains(clientId)));
    }

    /** For tests, with a decoder that doesn't call Google. */
    GoogleIdTokens(JwtDecoder decoder) {
        this.decoder = decoder;
    }

    public record Identity(String subject, String email, String name, boolean emailVerified) {
    }

    public Identity verify(String idToken) {
        try {
            var jwt = decoder.decode(idToken);
            var email = jwt.getClaimAsString("email");
            if (email == null) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google didn't share an email address");
            }
            return new Identity(jwt.getSubject(), email, jwt.getClaimAsString("name"),
                    Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified")));
        } catch (JwtException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google sign-in couldn't be verified");
        }
    }
}
