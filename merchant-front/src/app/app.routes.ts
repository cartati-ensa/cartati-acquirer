import { Routes } from '@angular/router';
import { authGuard } from './core/auth/auth.guard';
import { Checkout } from './pages/checkout/checkout';
import { Login } from './pages/login/login';
import { Orders } from './pages/orders/orders';
import { Register } from './pages/register/register';
import { Shop } from './pages/shop/shop';

export const routes: Routes = [
  { path: '', component: Shop, title: 'Boutique — Souk du Mellah' },
  // Comme sur Jumia ou Amazon : un compte boutique est demandé pour payer
  { path: 'paiement', component: Checkout, canActivate: [authGuard], title: 'Paiement — Souk du Mellah' },
  { path: 'commandes', component: Orders, canActivate: [authGuard], title: 'Mes commandes — Souk du Mellah' },
  { path: 'connexion', component: Login, title: 'Connexion — Souk du Mellah' },
  { path: 'inscription', component: Register, title: 'Créer un compte — Souk du Mellah' },
  { path: '**', redirectTo: '' },
];
