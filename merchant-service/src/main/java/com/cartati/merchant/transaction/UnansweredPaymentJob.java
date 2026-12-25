package com.cartati.merchant.transaction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * CFL-58 : paiements restés sans réponse du switch (contrat A→B, « Délais »). Relit leur état toutes les
 * 2 s puis demande l'annulation. Le travail à faire est lu en base : un redémarrage de A n'oublie rien.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "unanswered-payments.enabled", matchIfMissing = true)
public class UnansweredPaymentJob {

    private static final Logger log = LoggerFactory.getLogger(UnansweredPaymentJob.class);

    private final TransactionService service;

    public UnansweredPaymentJob(TransactionService service) {
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${unanswered-payments.interval-ms:2000}")
    public void run() {
        for (String transactionId : service.findUnanswered()) {
            try {
                service.resolveUnanswered(transactionId);
            } catch (RuntimeException e) {
                // Un paiement en erreur ne bloque pas les autres ; il sera repris au prochain passage.
                log.warn("Paiement sans réponse non résolu transactionId={} : {}",
                        transactionId, e.getClass().getSimpleName());
            }
        }
    }
}
