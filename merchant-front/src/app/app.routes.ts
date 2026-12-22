import { Routes } from '@angular/router';
import { Shop } from './pages/shop/shop';

export const routes: Routes = [
  { path: '', component: Shop, title: 'Boutique — Souk du Mellah' },
  {
    path: 'paiement',
    loadComponent: () => import('./pages/checkout/checkout').then((m) => m.Checkout),
    title: 'Paiement — Souk du Mellah',
  },
  {
    path: 'commandes',
    loadComponent: () => import('./pages/orders/orders').then((m) => m.Orders),
    title: 'Mes commandes — Souk du Mellah',
  },
  {
    path: 'commercant',
    loadComponent: () => import('./pages/merchant/merchant').then((m) => m.MerchantSpace),
    title: 'Espace commerçant — Souk du Mellah',
  },
  { path: '**', redirectTo: '' },
];
