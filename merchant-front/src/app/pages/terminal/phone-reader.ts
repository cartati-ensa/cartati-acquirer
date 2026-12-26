import { Component, DestroyRef, ElementRef, afterNextRender, inject, output, signal, viewChild } from '@angular/core';
import { WalletCode, readWalletCode } from '../../core/wallet-qr';

const SCAN_EVERY_MS = 160;
const MAX_SIDE = 720; // assez pour lire un QR, et rapide sur un vieux téléphone

/**
 * CFL-37 : lit le QR code du téléphone du client, par la caméra ou depuis une image. L'image reste dans le navigateur.
 * Le lecteur (jsQR) n'est chargé qu'à l'ouverture de cet écran.
 */
@Component({
  selector: 'app-phone-reader',
  template: `
    <div class="phone">
      <div class="view" [class.off]="!live()">
        <video #video muted playsinline aria-label="Image de la caméra"></video>
        <svg class="aim" viewBox="0 0 100 100" aria-hidden="true">
          <path d="M4 24V4h20M76 4h20v20M96 76v20H76M24 96H4V76" />
        </svg>
        @if (!live()) { <p>{{ problem() || 'Allumage de la caméra…' }}</p> }
      </div>
      <p class="tip" role="status" [class.wrong]="wrong()" data-testid="t-qr-tip">
        {{ wrong() || 'Placez le QR code du client dans le cadre.' }}
      </p>
      <input #file type="file" accept="image/*" class="visually-hidden" tabindex="-1" aria-hidden="true"
             (change)="readImage(file)" data-testid="t-qr-file" />
      <button type="button" class="pick" (click)="file.click()">Lire une image du QR code</button>
    </div>
  `,
  styles: `
    .phone { display: grid; gap: 12px; margin: 18px 46px 0; padding: 16px 14px 18px; border-radius: 28px; background: #0c0d18; color: #fff; text-align: center; animation: rise 0.45s cubic-bezier(0.2, 0.8, 0.2, 1); }
    .view { position: relative; display: grid; place-items: center; aspect-ratio: 1; border-radius: 16px; background: #1d2038; overflow: hidden; }
    video { grid-area: 1 / 1; width: 100%; height: 100%; object-fit: cover; }
    .off video { visibility: hidden; }
    .view p { grid-area: 1 / 1; padding: 0 34px; font-size: 0.95rem; line-height: 1.45; }
    .aim { position: absolute; inset: 9%; width: 82%; height: 82%; fill: none; stroke: var(--saffron); stroke-width: 3.5; stroke-linecap: round; stroke-linejoin: round; }
    .tip { font-size: 0.95rem; line-height: 1.4; }
    .wrong { color: #ffc9bd; font-weight: 600; }
    .pick { min-height: 44px; border: 0; background: none; color: #cfd1ff; font: 600 0.95rem var(--font-body); text-decoration: underline; text-underline-offset: 3px; cursor: pointer; }
    @keyframes rise { from { transform: translateY(70px); opacity: 0; } }
    @media (max-width: 380px) { .phone { margin-inline: 14px; } }
  `,
})
export class PhoneReader {
  private readonly video = viewChild.required<ElementRef<HTMLVideoElement>>('video');
  readonly scanned = output<WalletCode>();

  protected readonly live = signal(false);
  protected readonly problem = signal('');
  protected readonly wrong = signal('');

  private readonly canvas = document.createElement('canvas');
  private stream?: MediaStream;
  private timer?: ReturnType<typeof setTimeout>;
  private stopped = false;

  constructor() {
    afterNextRender(() => void this.start());
    inject(DestroyRef).onDestroy(() => this.stop());
  }

  private async start(): Promise<void> {
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } });
      if (this.stopped) {
        stream.getTracks().forEach((track) => track.stop()); // écran fermé pendant la demande d'autorisation
        return;
      }
      this.stream = stream;
      const video = this.video().nativeElement;
      video.srcObject = stream;
      await video.play();
      this.live.set(true);
      this.scan();
    } catch (error) {
      this.problem.set((error as Error)?.name === 'NotAllowedError'
        ? 'La caméra est refusée. Autorisez-la dans le navigateur, ou lisez une image du QR code.'
        : 'Pas de caméra disponible ici. Lisez une image du QR code.');
    }
  }

  private stop(): void {
    this.stopped = true;
    clearTimeout(this.timer);
    this.stream?.getTracks().forEach((track) => track.stop());
  }

  private scan(): void {
    this.timer = setTimeout(async () => {
      const video = this.video().nativeElement;
      if (video.videoWidth) {
        const text = await this.decode(video, video.videoWidth, video.videoHeight);
        if (text) {
          this.receive(text);
        }
      }
      if (!this.stopped) {
        this.scan();
      }
    }, SCAN_EVERY_MS);
  }

  async readImage(input: HTMLInputElement): Promise<void> {
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    try {
      const image = await createImageBitmap(file);
      const text = await this.decode(image, image.width, image.height);
      if (text) {
        this.receive(text);
      } else {
        this.wrong.set('Aucun QR code dans cette image. Cadrez-le de plus près.');
      }
    } catch {
      this.wrong.set('Cette image ne s’ouvre pas.');
    }
  }

  private async decode(source: CanvasImageSource, width: number, height: number): Promise<string | null> {
    const { default: jsQR } = await import('jsqr');
    const scale = Math.min(1, MAX_SIDE / Math.max(width, height));
    this.canvas.width = Math.round(width * scale);
    this.canvas.height = Math.round(height * scale);
    const context = this.canvas.getContext('2d', { willReadFrequently: true })!;
    context.drawImage(source, 0, 0, this.canvas.width, this.canvas.height);
    const pixels = context.getImageData(0, 0, this.canvas.width, this.canvas.height);
    return jsQR(pixels.data, pixels.width, pixels.height)?.data || null;
  }

  receive(text: string): void {
    if (this.stopped) {
      return;
    }
    const code = readWalletCode(text);
    if (!code) {
      this.wrong.set('Ce QR code n’est pas un paiement. Demandez au client d’ouvrir son portefeuille.');
      return;
    }
    this.stop(); // un seul paiement par QR, même s'il reste devant la caméra
    this.scanned.emit(code);
  }
}
