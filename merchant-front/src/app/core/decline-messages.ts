import { DeclineCode } from './payment.models';

/** Libellés client : on n'affiche jamais le détail technique, seulement un message compréhensible. */
const MESSAGES: Record<DeclineCode, string> = {
  SOLDE_INSUFFISANT: 'Solde insuffisant sur la carte.',
  CARTE_BLOQUEE: "Cette carte n'est pas utilisable. Contactez votre banque.",
  CARTE_EXPIREE: 'La carte est expirée.',
  PLAFOND_DEPASSE: 'Le plafond de paiement de la carte est atteint.',
  OTP_INVALIDE: 'Code de vérification incorrect ou expiré.',
  SUSPICION_FRAUDE: 'Paiement refusé par mesure de sécurité. Vérifiez les informations de la carte.',
  BANQUE_INDISPONIBLE: 'Votre banque ne répond pas. Aucun montant n’a été débité, réessayez plus tard.',
};

export function declineMessage(code: DeclineCode | null): string {
  return code ? MESSAGES[code] : 'Paiement refusé.';
}
