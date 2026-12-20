import { Routes } from '@angular/router';
import { Checkout } from './pages/checkout/checkout';
import { MerchantSpace } from './pages/merchant/merchant';
import { Shop } from './pages/shop/shop';

export const routes: Routes = [
  { path: '', component: Shop, title: 'Boutique — Souk du Mellah' },
  { path: 'paiement', component: Checkout, title: 'Paiement — Souk du Mellah' },
  { path: 'commercant', component: MerchantSpace, title: 'Espace commerçant — Souk du Mellah' },
  { path: '**', redirectTo: '' },
];
