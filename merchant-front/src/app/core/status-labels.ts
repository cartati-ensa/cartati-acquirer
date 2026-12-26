import { TransactionStatus } from './payment.models';

export const STATUS_LABELS: Record<TransactionStatus, string> = {
  EN_ATTENTE: 'En attente',
  AUTORISEE: 'Acceptée',
  REFUSEE: 'Refusée',
  ANNULEE: 'Annulée',
  CAPTUREE: 'Capturée',
  REMBOURSEE: 'Remboursée',
};
