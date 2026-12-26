import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MerchantApi } from '../../core/merchant-api';
import { DailyStatement, MerchantApiError } from '../../core/merchant-space.models';
import { formatMad } from '../../core/money';
import { statementPdf } from '../../core/statement-pdf';
import { STATUS_LABELS } from '../../core/status-labels';

/** CFL-59 : relevé journalier du commerçant, totaux par statut, export CSV et PDF. Les totaux viennent du serveur. */
@Component({
  selector: 'app-statement',
  imports: [ReactiveFormsModule],
  templateUrl: './statement.html',
  styleUrl: './statement.scss',
})
export class Statement implements OnInit {
  private readonly api = inject(MerchantApi);
  readonly token = input.required<string>();
  readonly expired = output<void>();

  protected readonly formatMad = formatMad;
  protected readonly labels = STATUS_LABELS;

  /** Jour UTC, comme les filtres de la liste. */
  protected readonly date = inject(FormBuilder).nonNullable.control(
    new Date().toISOString().slice(0, 10), Validators.required);
  protected readonly statement = signal<DailyStatement | null>(null);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    if (this.date.invalid || this.loading()) return;
    this.start();
    this.statement.set(null);
    this.api.dailyStatement(this.token(), this.date.value).subscribe({
      next: (statement) => {
        this.loading.set(false);
        this.statement.set(statement);
      },
      error: (e: MerchantApiError) => this.fail(e, 'Impossible de charger le relevé, réessayez.'),
    });
  }

  /** Le jeton est dans un en-tête : un simple lien ne suffit pas, le fichier passe par un Blob. */
  protected downloadCsv(date: string): void {
    if (this.loading()) return;
    this.start();
    this.api.dailyStatementCsv(this.token(), date).subscribe({
      next: (file) => {
        this.loading.set(false);
        save(file, `releve-${date}.csv`);
      },
      error: (e: MerchantApiError) => this.fail(e, 'Export impossible, réessayez.'),
    });
  }

  /** Le PDF est mis en page dans le navigateur, avec les totaux du serveur déjà affichés. */
  protected async downloadPdf(statement: DailyStatement): Promise<void> {
    if (this.loading()) return;
    this.start();
    try {
      save(await statementPdf(statement), `releve-${statement.date}.pdf`);
    } catch {
      this.error.set('Export impossible, réessayez.');
    } finally {
      this.loading.set(false);
    }
  }

  private start(): void {
    this.loading.set(true);
    this.error.set(null);
  }

  private fail(e: MerchantApiError, message: string): void {
    this.loading.set(false);
    if (e === 'UNAUTHORIZED') {
      this.expired.emit();
    } else {
      this.error.set(message);
    }
  }
}

function save(file: Blob, name: string): void {
  const link = document.createElement('a');
  link.href = URL.createObjectURL(file);
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href));
}
