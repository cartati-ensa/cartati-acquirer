package com.bankati.gateway.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CFL-19 : un compte bloqué perd l'accès tout de suite, même avec un jeton encore valide.
 *
 * Un JWT reste valable jusqu'à son expiration (1 h) : sa signature ne dit pas si le compte a été bloqué depuis.
 * La gateway le demande donc à user-service (GET /api/users/me, qui refuse déjà un compte bloqué) et garde la
 * réponse 10 secondes, pour ne pas doubler chaque requête.
 *
 * Si user-service ne répond pas, on garde la dernière réponse connue, sinon on accepte le jeton signé : une panne
 * de user-service ne coupe pas les sessions en cours. Un compte déjà vu bloqué reste refusé.
 */
@Component
public class AccountStatusClient {

    private static final Logger log = LoggerFactory.getLogger(AccountStatusClient.class);

    private static final String USER_ID_HEADER = "X-User-Id";
    private static final Duration TIMEOUT = Duration.ofSeconds(2);
    private static final long CACHE_NANOS = Duration.ofSeconds(10).toNanos();
    private static final int MAX_ENTRIES = 10_000;

    private record Entry(boolean active, long checkedAt) {
        boolean isFresh() {
            return System.nanoTime() - checkedAt < CACHE_NANOS;
        }
    }

    private final WebClient userService;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    public AccountStatusClient(WebClient.Builder builder) {
        this.userService = builder.build();
    }

    public Mono<Boolean> isActive(String userId) {
        Entry known = cache.get(userId);
        if (known != null && known.isFresh()) {
            return Mono.just(known.active());
        }
        return askUserService(userId)
                .timeout(TIMEOUT)
                .onErrorResume(error -> {
                    log.warn("Statut du compte {} non vérifié ({})", userId, error.getClass().getSimpleName());
                    return Mono.just(known == null || known.active());
                })
                .doOnNext(active -> remember(userId, active));
    }

    private Mono<Boolean> askUserService(String userId) {
        return userService.get()
                .uri("http://user-service/api/users/me")
                .header(USER_ID_HEADER, userId)
                .exchangeToMono(response -> {
                    int status = response.statusCode().value();
                    if (status == 200) {
                        return response.releaseBody().thenReturn(true);
                    }
                    if (status == 401 || status == 403) { // compte supprimé, bloqué, ou mot de passe à changer
                        return response.releaseBody().thenReturn(false);
                    }
                    return response.releaseBody()
                            .then(Mono.error(new IllegalStateException("user-service a répondu " + status)));
                });
    }

    private void remember(String userId, boolean active) {
        if (cache.size() >= MAX_ENTRIES) {
            cache.values().removeIf(entry -> !entry.isFresh());
        }
        cache.put(userId, new Entry(active, System.nanoTime()));
    }
}
