import { Component, computed, inject, input } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';

interface Art {
  bg: string;
  star: string;
  ink: string;
  glyph: string; // contenu SVG du produit, dessiné sur une grille 200 × 150
}

/** Illustrations dessinées : une étoile de zellige par produit et la silhouette de l'objet. */
const ARTS: Record<string, Art> = {
  // Café moulu : sachet kraft
  P1: {
    bg: '#3b2a20', star: '#5a3f2e', ink: '#e7b77a',
    glyph: `<path d="M78 44h44l6 14v56a6 6 0 0 1-6 6H78a6 6 0 0 1-6-6V58z"/><path d="M72 58h56" stroke="#3b2a20" stroke-width="4"/><circle cx="100" cy="88" r="12" fill="#3b2a20"/><path d="M100 78c-5 6-5 14 0 20" stroke="#e7b77a" stroke-width="3" fill="none"/>`,
  },
  // Huile d'argan : flacon
  P2: {
    bg: '#e9b44c', star: '#f2c96f', ink: '#5b3a06',
    glyph: `<rect x="92" y="30" width="16" height="14" rx="2"/><path d="M86 48h28l6 12v54a6 6 0 0 1-6 6H86a6 6 0 0 1-6-6V60z"/><rect x="86" y="74" width="28" height="22" rx="2" fill="#f7dfa4"/>`,
  },
  // Tajine : couvercle conique et plat
  P3: {
    bg: '#0e7a63', star: '#1b9479', ink: '#f6e3c6',
    glyph: `<circle cx="100" cy="36" r="6"/><path d="M100 40c-10 20-30 44-46 62h92c-16-18-36-42-46-62z"/><path d="M44 104h112l-10 14H54z"/>`,
  },
  // Casque audio
  P4: {
    bg: '#3a3fd0', star: '#4e54e0', ink: '#ffffff',
    glyph: `<path d="M64 98V86a36 36 0 0 1 72 0v12" fill="none" stroke="#ffffff" stroke-width="9" stroke-linecap="round"/><rect x="54" y="90" width="22" height="34" rx="8"/><rect x="124" y="90" width="22" height="34" rx="8"/>`,
  },
};

/**
 * Le SVG est construit uniquement à partir des constantes ci-dessus (et du nom du produit échappé) :
 * aucune donnée saisie par l'utilisateur, d'où bypassSecurityTrustHtml (le sanitizer d'Angular retire le SVG).
 */
@Component({
  selector: 'app-product-art',
  template: '',
  host: { '[innerHTML]': 'svg()' },
  styles: `:host { display: block; line-height: 0; } :host ::ng-deep svg { width: 100%; height: auto; display: block; }`,
})
export class ProductArt {
  private readonly sanitizer = inject(DomSanitizer);
  readonly productId = input.required<string>();
  readonly label = input('');

  protected readonly svg = computed<SafeHtml>(() => {
    const art = ARTS[this.productId()] ?? ARTS['P1'];
    // Étoile à huit branches (deux carrés superposés), derrière l'objet
    const star = `<g fill="${art.star}"><rect x="48" y="23" width="104" height="104"/><rect x="48" y="23" width="104" height="104" transform="rotate(45 100 75)"/></g>`;
    return this.sanitizer.bypassSecurityTrustHtml(
      `<svg viewBox="0 0 200 150" role="img" aria-label="${escapeAttr(this.label())}"><rect width="200" height="150" fill="${art.bg}"/>${star}<g fill="${art.ink}">${art.glyph}</g></svg>`,
    );
  });
}

function escapeAttr(value: string): string {
  return value.replace(/[&"<>]/g, (c) => ({ '&': '&amp;', '"': '&quot;', '<': '&lt;', '>': '&gt;' })[c]!);
}
