package com.cartati.merchant.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Émission et vérification réelles des JWT (Nimbus), sans contexte Spring. */
class ShopJwtTest {

    private static final String SECRET = "test-secret-de-la-boutique-cartati-32-octets-minimum";

    private RevokedTokenRepository revoked;
    private JwtEncoder encoder;
    private JwtDecoder decoder;
    private ShopTokenService tokens;

    @BeforeEach
    void setUp() {
        SecretKey key = ShopJwt.hmacKey(SECRET);
        revoked = mock(RevokedTokenRepository.class);
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        decoder = ShopJwt.decoder(key, revoked);
        tokens = new ShopTokenService(encoder, revoked, 60);
    }

    private String sign(JwtEncoder with, JwtClaimsSet claims) {
        return with.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private JwtClaimsSet.Builder validClaims() {
        Instant now = Instant.now();
        return JwtClaimsSet.builder().issuer(ShopJwt.ISSUER).audience(List.of(ShopJwt.AUDIENCE))
                .subject(UUID.randomUUID().toString()).id(UUID.randomUUID().toString())
                .issuedAt(now).expiresAt(now.plusSeconds(600)).claim("scope", "customer");
    }

    @Test
    void jeton_emis_est_accepte_avec_sujet_scope_et_expiration() {
        UUID customerId = UUID.randomUUID();
        ShopTokenService.IssuedToken issued = tokens.issue(customerId);

        Jwt jwt = decoder.decode(issued.value());

        assertThat(jwt.getSubject()).isEqualTo(customerId.toString());
        assertThat(jwt.getClaimAsString("scope")).isEqualTo("customer");
        assertThat(jwt.getExpiresAt()).isEqualTo(issued.expiresAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        assertThat(jwt.getId()).isNotBlank();
    }

    @Test
    void jeton_modifie_est_refuse() {
        String token = tokens.issue(UUID.randomUUID()).value();
        String[] parts = token.split("\\.");
        String forged = parts[0] + "." + validPayloadOf(UUID.randomUUID()) + "." + parts[2];

        assertThatThrownBy(() -> decoder.decode(forged)).isInstanceOf(JwtException.class);
    }

    private String validPayloadOf(UUID other) {
        String json = "{\"iss\":\"cartati-shop\",\"aud\":[\"cartati-shop\"],\"sub\":\"" + other
                + "\",\"scope\":\"customer\",\"exp\":" + (Instant.now().getEpochSecond() + 600) + "}";
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes());
    }

    @Test
    void jeton_signe_avec_une_autre_cle_est_refuse() {
        JwtEncoder other = new NimbusJwtEncoder(new ImmutableSecret<>(
                ShopJwt.hmacKey("une-autre-cle-par-exemple-celle-de-la-banque-32")));
        assertThatThrownBy(() -> decoder.decode(sign(other, validClaims().build()))).isInstanceOf(JwtException.class);
    }

    @Test
    void mauvais_emetteur_ou_audience_refuses() {
        assertThatThrownBy(() -> decoder.decode(sign(encoder, validClaims().issuer("user-service").build())))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(sign(encoder, validClaims().audience(List.of("bank")).build())))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void jeton_expire_refuse() {
        Instant past = Instant.now().minusSeconds(3600);
        JwtClaimsSet expired = validClaims().issuedAt(past.minusSeconds(60)).expiresAt(past).build();
        assertThatThrownBy(() -> decoder.decode(sign(encoder, expired))).isInstanceOf(JwtException.class);
    }

    @Test
    void jeton_revoque_refuse_et_revocation_enregistree() {
        ShopTokenService.IssuedToken issued = tokens.issue(UUID.randomUUID());
        Jwt jwt = decoder.decode(issued.value());

        tokens.revoke(jwt);
        verify(revoked).save(org.mockito.ArgumentMatchers.<RevokedToken>argThat(r -> r.getJti().equals(jwt.getId())));

        when(revoked.existsById(anyString())).thenReturn(true);
        assertThatThrownBy(() -> decoder.decode(issued.value())).isInstanceOf(JwtException.class);
    }

    @Test
    void secret_absent_ou_trop_court_empeche_le_demarrage() {
        assertThatThrownBy(() -> ShopJwt.hmacKey(null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ShopJwt.hmacKey("trop-court")).isInstanceOf(IllegalStateException.class);
    }
}
