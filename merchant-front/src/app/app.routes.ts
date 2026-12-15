import { Routes } from '@angular/router';
import { Checkout } from './pages/checkout/checkout';
import { Shop } from './pages/shop/shop';

export const routes: Routes = [
  { path: '', component: Shop, title: 'Boutique — CARTATI' },
  { path: 'paiement', component: Checkout, title: 'Paiement — CARTATI' },
  { path: '**', redirectTo: '' },
];
