import { Component, input } from '@angular/core';

export type IconName =
  | 'store' | 'receipt' | 'chart' | 'bank' | 'bag' | 'search' | 'plus' | 'minus' | 'trash' | 'close' | 'check'
  | 'lock' | 'copy' | 'back' | 'print' | 'clock' | 'refresh' | 'bowl' | 'drop' | 'lantern' | 'external';

/** Icônes au trait dessinées pour la boutique (grille 24, trait 1,8), sans police ni bibliothèque externe. */
@Component({
  selector: 'app-icon',
  host: { 'aria-hidden': 'true' },
  template: `
    <svg viewBox="0 0 24 24">
      @switch (name()) {
        @case ('store') { <path d="M4 10v9.5h16V10M3 9.2 5 4.5h14l2 4.7a3 3 0 0 1-6 0 3 3 0 0 1-6 0 3 3 0 0 1-6 0ZM9.5 19.5V14h5v5.5" /> }
        @case ('receipt') { <path d="M5.5 3.5v17l2.2-1.5 2.1 1.5L12 19l2.2 1.5 2.1-1.5 2.2 1.5v-17zM9 8.5h6M9 12.5h6" /> }
        @case ('chart') { <path d="M4 4v16h16M8.5 16v-4M12.5 16V7.5M16.5 16v-6.5" /> }
        @case ('bank') { <path d="M3.5 9 12 4l8.5 5zM5.5 9v8M10 9v8M14 9v8M18.5 9v8M3.5 20h17M4.5 17h15" /> }
        @case ('bag') { <path d="M5 8h14l-1 12H6zM8.5 8a3.5 3.5 0 0 1 7 0" /> }
        @case ('search') { <path d="M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13ZM15.3 15.3 20 20" /> }
        @case ('plus') { <path d="M12 5.5v13M5.5 12h13" /> }
        @case ('minus') { <path d="M5.5 12h13" /> }
        @case ('trash') { <path d="M4.5 7h15M9.5 7V4.5h5V7M6.5 7l.8 12.5h9.4L17.5 7M10.2 10.5v5.5M13.8 10.5v5.5" /> }
        @case ('close') { <path d="m6 6 12 12M18 6 6 18" /> }
        @case ('check') { <path d="m5 12.5 4.5 4.5L19 7.5" /> }
        @case ('lock') { <path d="M6 10.5h12v9H6zM8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5" /> }
        @case ('copy') { <path d="M8.5 8.5h11v11h-11zM15.5 8.5v-4h-11v11h4" /> }
        @case ('back') { <path d="M19 12H5.5M11 6l-6 6 6 6" /> }
        @case ('print') { <path d="M7 9V4h10v5M7 17H4V9h16v8h-3M7 14h10v6H7z" /> }
        @case ('clock') { <path d="M12 20a8 8 0 1 0 0-16 8 8 0 0 0 0 16ZM12 7.5V12l3 2" /> }
        @case ('refresh') { <path d="M19.5 12a7.5 7.5 0 1 1-2.3-5.4L19.5 9M19.5 4.5V9H15" /> }
        @case ('bowl') { <path d="M3.5 11h17a8.5 8.5 0 0 1-5 7.7V20h-7v-1.3a8.5 8.5 0 0 1-5-7.7ZM8 8c0-1.5 1.3-1.5 1.3-3M12.5 8c0-1.5 1.3-1.5 1.3-3" /> }
        @case ('drop') { <path d="M12 3.5c3.5 4.3 6 7.3 6 10.5a6 6 0 0 1-12 0c0-3.2 2.5-6.2 6-10.5ZM9.5 14.5a2.7 2.7 0 0 0 2.5 2.5" /> }
        @case ('lantern') { <path d="M12 2.5v2.5M8.5 8 12 5l3.5 3M7 8h10l-1 11H8zM12 11v5M9 21.5h6" /> }
        @case ('external') { <path d="M13.5 5H19v5.5M19 5l-8 8M10 6H5v13h13v-5" /> }
      }
    </svg>
  `,
  styles: `
    :host { display: inline-flex; flex: none; width: 1.35em; height: 1.35em; }
    svg { width: 100%; height: 100%; fill: none; stroke: currentColor; stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }
  `,
})
export class Icon {
  readonly name = input.required<IconName>();
}
