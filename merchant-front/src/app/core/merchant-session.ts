import { readJson, session, writeJson } from './storage';

export type MerchantView = 'terminal' | 'list' | 'statement';

/** Session du commerçant dans cet onglet : elle survit à un rechargement, pas à la fermeture de l'onglet. */
export interface MerchantSession {
  token: string;
  view: MerchantView;
}

const KEY = 'souk-commercant';

export function loadSession(now = Date.now()): MerchantSession | null {
  const saved = readJson(session, KEY) as Partial<MerchantSession> | null;
  if (typeof saved?.token !== 'string' || isExpired(saved.token, now)) {
    return null;
  }
  return { token: saved.token, view: saved.view === 'terminal' || saved.view === 'statement' ? saved.view : 'list' };
}

export function saveSession(value: MerchantSession | null): void {
  writeJson(session, KEY, value);
}

/** Lecture de la date seulement : c'est la Gateway qui vérifie le jeton. Illisible : elle répondra 401. */
function isExpired(token: string, now: number): boolean {
  try {
    const payload = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
    return typeof payload.exp === 'number' && payload.exp * 1000 <= now;
  } catch {
    return false;
  }
}
