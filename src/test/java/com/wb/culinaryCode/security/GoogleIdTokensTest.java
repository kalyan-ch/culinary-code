package com.wb.culinaryCode.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.server.ResponseStatusException;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real signature and claim checks, against tokens signed with a local key instead of Google's. */
class GoogleIdTokensTest {

    private static final String CLIENT_ID = "our-client.apps.googleusercontent.com";
    private static KeyPair keys;
    private static GoogleIdTokens tokens;

    @BeforeAll
    static void setUp() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
        var decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) keys.getPublic()).build();
        decoder.setJwtValidator(GoogleIdTokens.validator(CLIENT_ID));
        tokens = new GoogleIdTokens(decoder);
    }

    private static JWTClaimsSet.Builder claims() {
        return new JWTClaimsSet.Builder().issuer("https://accounts.google.com").audience(CLIENT_ID)
                .subject("google-123").claim("email", "cook@example.com").claim("email_verified", true)
                .claim("name", "Cook").expirationTime(Date.from(Instant.now().plusSeconds(300)));
    }

    private static String sign(JWTClaimsSet claims) throws Exception {
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner(keys.getPrivate()));
        return jwt.serialize();
    }

    private static void rejected(String token) {
        assertThatThrownBy(() -> tokens.verify(token))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    @DisplayName("a valid token for our client gives the Google identity")
    void valid() throws Exception {
        assertThat(tokens.verify(sign(claims().build())))
                .isEqualTo(new GoogleIdTokens.Identity("google-123", "cook@example.com", "Cook", true));
    }

    @Test
    @DisplayName("a token issued for another app's client is rejected")
    void otherAudience() throws Exception {
        rejected(sign(claims().audience("someone-else.apps.googleusercontent.com").build()));
    }

    @Test
    @DisplayName("a token not issued by Google is rejected")
    void otherIssuer() throws Exception {
        rejected(sign(claims().issuer("https://evil.example.com").build()));
    }

    @Test
    @DisplayName("an expired token is rejected")
    void expired() throws Exception {
        rejected(sign(claims().expirationTime(Date.from(Instant.now().minusSeconds(3600))).build()));
    }

    @Test
    @DisplayName("a token signed with a different key is rejected")
    void forged() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims().build());
        jwt.sign(new RSASSASigner(generator.generateKeyPair().getPrivate()));
        rejected(jwt.serialize());
    }

    @Test
    @DisplayName("no email claim is a 401, since accounts are keyed by email")
    void noEmail() throws Exception {
        rejected(sign(claims().claim("email", null).build()));
    }
}
