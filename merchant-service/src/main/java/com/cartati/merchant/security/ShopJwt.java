package com.cartati.merchant.security;

import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * JWT des clients de la boutique (HS256).
 *
 * Clé distincte du JWT_SECRET de la banque (user-service / gateway) : un jeton de la boutique ne peut pas
 * servir à appeler la banque, et une fuite de merchant-service ne permet pas de fabriquer un jeton ADMIN.
 * Vérifiés : signature, algorithme, émetteur, audience, expiration (avec 60 s de tolérance), révocation.
 */
public final class ShopJwt {

    public static final String ISSUER = "cartati-shop";
    public static final String AUDIENCE = "cartati-shop";
    public static final String SCOPE = "customer";
    static final int MIN_SECRET_BYTES = 32;

    private ShopJwt() {}

    /** Refuse de démarrer sans secret ou avec un secret trop court (HS256 : 256 bits minimum). */
    public static SecretKey hmacKey(String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "SHOP_JWT_SECRET manquant ou trop court : " + MIN_SECRET_BYTES + " octets minimum");
        }
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public static NimbusJwtDecoder decoder(SecretKey key, RevokedTokenRepository revoked) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();

        OAuth2TokenValidator<Jwt> audience = jwt -> {
            List<String> aud = jwt.getAudience();
            return aud != null && aud.contains(AUDIENCE)
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(invalid("Audience incorrecte"));
        };
        OAuth2TokenValidator<Jwt> notRevoked = jwt -> jwt.getId() != null && !revoked.existsById(jwt.getId())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(invalid("Jeton révoqué"));

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER), audience, notRevoked));
        return decoder;
    }

    private static OAuth2Error invalid(String description) {
        return new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, description, null);
    }
}
