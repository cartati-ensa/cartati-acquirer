import { Component, computed, inject, input } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';

interface Art {
  bg: string;
  star: string;
  ink: string;
  glyph: string; // contenu SVG du produit, dessiné sur une grille 200 × 150
}

const BROWN = { bg: '#3b2a20', star: '#553b2b', ink: '#e7b77a' };
const SAFFRON = { bg: '#e9b44c', star: '#f2c96f', ink: '#5b3a06' };
const ZELLIGE = { bg: '#0e7a63', star: '#1b9479', ink: '#f6e3c6' };
const MAJORELLE = { bg: '#3a3fd0', star: '#5257e4', ink: '#ffffff' };
const TERRACOTTA = { bg: '#b8502c', star: '#cf6a42', ink: '#fbe3cc' };
const ROSE = { bg: '#e7a3ad', star: '#f2c0c6', ink: '#7a2338' };

/** Illustrations dessinées : une étoile de zellige par produit et la silhouette de l'objet. */
const ARTS: Record<string, Art> = {
  // Café moulu : sachet kraft
  P1: { ...BROWN, glyph: `<path d="M78 34h44l6 16v64a6 6 0 0 1-6 6H78a6 6 0 0 1-6-6V50z"/><path d="M72 50h56" stroke="#3b2a20" stroke-width="3"/><path d="M78 34h44l2 6H76z" fill="#c8945a"/><circle cx="100" cy="84" r="17" fill="#3b2a20"/><path d="M92 74c12 2 16 10 16 20-12-2-16-10-16-20z" fill="#e7b77a"/><path d="M93 75c3 8 8 12 14 18" stroke="#3b2a20" stroke-width="2" fill="none"/>` },
  // Huile d'argan : flacon et amande
  P2: { ...SAFFRON, glyph: `<rect x="91" y="24" width="18" height="16" rx="3"/><path d="M85 44h30l8 14v56a7 7 0 0 1-7 7H84a7 7 0 0 1-7-7V58z"/><rect x="77" y="68" width="46" height="34" fill="#fbeabf"/><path d="M100 74c8 5 8 17 0 22-8-5-8-17 0-22z" fill="#5b3a06"/><path d="M100 78v14" stroke="#fbeabf" stroke-width="1.6"/>` },
  // Tajine : couvercle conique et plat
  P3: { ...ZELLIGE, glyph: `<circle cx="100" cy="33" r="7"/><path d="M100 37c-7 24-26 44-44 62h88c-18-18-37-38-44-62z"/><path d="M69 86h62l8 8H61z" fill="#c4552d"/><path d="M42 101h116l-13 17H55z"/><path d="M50 108h100l-3 4H53z" fill="#c4552d"/>` },
  // Tapis berbère : losanges
  P4: { ...MAJORELLE, glyph: `<path d="M64 28h72v94H64z" fill="#f7efe0"/><path d="M64 28v94M136 28v94" stroke="#c4552d" stroke-width="5"/><path d="M100 36l22 19-22 19-22-19zM100 76l22 19-22 19-22-19z" fill="none" stroke="#191b2e" stroke-width="3.5"/><path d="M100 47l9 8-9 8-9-8zM100 87l9 8-9 8-9-8z" fill="#c4552d"/><path d="M68 22v6M76 22v6M84 22v6M92 22v6M100 22v6M108 22v6M116 22v6M124 22v6M132 22v6M68 122v6M76 122v6M84 122v6M92 122v6M100 122v6M108 122v6M116 122v6M124 122v6M132 122v6" stroke="#f7efe0" stroke-width="2.5"/>` },
  // Thé à la menthe : verre et feuilles
  P5: { ...ZELLIGE, glyph: `<path d="M74 54h52l-7 60a6 6 0 0 1-6 5H87a6 6 0 0 1-6-5z" fill="#ffffff" fill-opacity="0.28"/><path d="M76.5 70h47l-5 42a4 4 0 0 1-4 3.5H85.5a4 4 0 0 1-4-3.5z" fill="#e9b44c"/><path d="M74 54h52" stroke="#f6e3c6" stroke-width="3.5" stroke-linecap="round"/><path d="M80 90h40" stroke="#f6e3c6" stroke-width="2" stroke-dasharray="4 4"/><path d="M98 66C82 62 76 48 78 32c14 4 22 16 20 34z" fill="#bfe3a1"/><path d="M102 66c-2-16 6-28 22-32 2 16-6 28-22 32z" fill="#8fcb7a"/><path d="M98 66C92 54 86 44 80 35M102 66c6-12 13-20 20-29" stroke="#0e7a63" stroke-width="1.6" fill="none"/>` },
  // Miel : pot et cuillère
  P6: { ...BROWN, glyph: `<rect x="70" y="42" width="60" height="14" rx="4" fill="#f7efe0"/><path d="M72 58h56a8 8 0 0 1 6 8v44a10 10 0 0 1-10 10H76a10 10 0 0 1-10-10V66a8 8 0 0 1 6-8z" fill="#eda52b"/><path d="M80 74h40v30H80z" fill="#f7efe0"/><path d="M100 79l8.7 5v10l-8.7 5-8.7-5V84z" fill="#eda52b"/><path d="M130 24l-14 18" stroke="#c8945a" stroke-width="5" stroke-linecap="round"/>` },
  // Ras el hanout : cône d'épices dans un bol
  P7: { ...TERRACOTTA, glyph: `<path d="M100 28l38 54H62z" fill="#f2b233"/><path d="M100 28l14 54H86z" fill="#e08e1c"/><path d="M52 82h96c0 22-16 36-34 36H86c-18 0-34-14-34-36z"/><path d="M58 92h84" stroke="#3a3fd0" stroke-width="5"/><path d="M62 101l8-6 8 6 8-6 8 6 6-6 6 6 8-6 8 6 8-6 8 6" fill="none" stroke="#3a3fd0" stroke-width="2.5"/>` },
  // Savon noir : pot ouvert
  P8: { ...ZELLIGE, glyph: `<path d="M62 62h76v46a12 12 0 0 1-12 12H74a12 12 0 0 1-12-12z"/><ellipse cx="100" cy="62" rx="38" ry="11" fill="#2b2016"/><path d="M80 60c8-8 14 4 22-3s12-2 18 4c-8 6-32 7-40-1z" fill="#6b5436"/><path d="M62 80h76v24H62z" fill="#0a4f40"/><path d="M88 92c8-10 16-10 24 0-8 10-16 10-24 0z" fill="#bfe3a1"/>` },
  // Eau de rose : vaporisateur
  P9: { ...ROSE, glyph: `<rect x="90" y="26" width="20" height="18" rx="3" fill="#e9b44c"/><path d="M84 48h32a10 10 0 0 1 10 10v54a9 9 0 0 1-9 9H83a9 9 0 0 1-9-9V58a10 10 0 0 1 10-10z" fill="#fff4f3"/><circle cx="100" cy="84" r="17"/><path d="M100 73a11 11 0 0 1 11 11 8 8 0 0 1-8 8 6 6 0 0 1-6-6 4 4 0 0 1 4-4" fill="none" stroke="#f2c0c6" stroke-width="2.6" stroke-linecap="round"/>` },
  // Théière marocaine
  P10: { ...TERRACOTTA, glyph: `<circle cx="100" cy="27" r="5"/><path d="M84 50c2-14 9-19 16-19s14 5 16 19z" fill="#e2e4ee"/><path d="M134 62c20-6 24 34-4 38" fill="none" stroke="#e2e4ee" stroke-width="7" stroke-linecap="round"/><path d="M72 88C54 84 58 62 42 56l6-6c20 4 20 20 30 22z" fill="#c9ccda"/><path d="M78 52h44c14 14 18 44 2 58H76c-16-14-12-44 2-58z" fill="#e2e4ee"/><path d="M68 80h64" stroke="#8d91a8" stroke-width="2"/><path d="M76 74l6-8 6 8 6-8 6 8 6-8 6 8 6-8 6 8" fill="none" stroke="#8d91a8" stroke-width="2"/><path d="M78 110h44l6 9H72z" fill="#c9ccda"/>` },
  // Babouches
  P11: { ...MAJORELLE, glyph: `<path d="M83 30c-14 0-22 16-22 40 0 20-4 50 20 50s20-26 20-46c0-24-6-44-18-44z" fill="#f2b233"/><path d="M81 68c10 0 16 5 20 10-2-24-4-48-18-48S62 48 61 74c5-4 12-6 20-6z" fill="#d98f16"/><path d="M119 30c14 0 22 16 22 40 0 20 4 50-20 50s-20-26-20-46c0-24 6-44 18-44z" fill="#f2b233"/><path d="M121 68c-10 0-16 5-20 10 2-24 4-48 18-48s21 18 22 44c-5-4-12-6-20-6z" fill="#d98f16"/><path d="M76 50l6-7 6 7-6 7zM114 50l6-7 6 7-6 7z" fill="#fff4d6"/>` },
  // Lanterne ajourée
  P12: { bg: '#191b2e', star: '#2c2f52', ink: '#e9b44c', glyph: `<circle cx="100" cy="22" r="6" fill="none" stroke="#e9b44c" stroke-width="3"/><path d="M100 28l24 22H76z"/><path d="M74 52h52v52H74z" fill="#ffdf8f"/><path d="M74 52v52M91 52v52M109 52v52M126 52v52M74 78h52" stroke="#b27a16" stroke-width="3.5"/><path d="M82.5 58l4.5 7-4.5 7-4.5-7zM100 58l5 7-5 7-5-7zM117.5 58l4.5 7-4.5 7-4.5-7zM82.5 84l4.5 7-4.5 7-4.5-7zM100 84l5 7-5 7-5-7zM117.5 84l4.5 7-4.5 7-4.5-7z" fill="#c4552d"/><path d="M68 48h64v7H68zM68 102h64v7H68z"/><path d="M80 109h40l-8 13H88z"/>` },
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
      `<svg viewBox="0 0 200 150" ${this.label() ? `role="img" aria-label="${escapeAttr(this.label())}"` : 'aria-hidden="true"'}><rect width="200" height="150" fill="${art.bg}"/>${star}<g fill="${art.ink}">${art.glyph}</g></svg>`,
    );
  });
}

function escapeAttr(value: string): string {
  return value.replace(/[&"<>]/g, (c) => ({ '&': '&amp;', '"': '&quot;', '<': '&lt;', '>': '&gt;' })[c]!);
}
