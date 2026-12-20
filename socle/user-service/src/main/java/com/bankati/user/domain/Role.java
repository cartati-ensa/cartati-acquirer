package com.bankati.user.domain;

/**
 * Profils de la banque.
 * <ul>
 *   <li>ADMIN : administre la plateforme, crée les agents et les commerçants.</li>
 *   <li>AGENT : travaille en agence, crée les clients.</li>
 *   <li>CLIENT : porteur de carte, accède à son espace.</li>
 *   <li>MERCHANT : commerçant de la banque acquéreur, accède à son espace commerçant
 *       (transactions, remboursements, relevé — CFL-57). Créé uniquement par un ADMIN.</li>
 * </ul>
 */
public enum Role {
    ADMIN,
    AGENT,
    CLIENT,
    MERCHANT
}
