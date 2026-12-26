import { DailyStatement } from './merchant-space.models';
import { statementPdf } from './statement-pdf';

const statement: DailyStatement = {
  merchantId: 'M-0001', date: '2026-12-20', currency: 'MAD',
  totals: [{ status: 'CAPTUREE', count: 2, amountCents: 5020, refundedCents: 1005 }],
  capturedCents: 5020, refundedCents: 1005, netCents: 4015,
};

describe('Relevé en PDF (CFL-59)', () => {
  it('produit un vrai PDF d’une page, avec les polices du site', async () => {
    const pdf = await statementPdf(statement);
    const content = await pdf.text();
    expect(pdf.type).toBe('application/pdf');
    expect(content.startsWith('%PDF-')).toBeTrue();
    expect(content).toContain('/Count 1');
    expect(content).toContain('/BaseFont /Display');
    expect(content).toContain('/BaseFont /Body');
  });

  it('accepte un très gros montant et un jour sans paiement', async () => {
    await expectAsync(statementPdf({ ...statement, capturedCents: 99_999_999_999 })).toBeResolved();
    await expectAsync(statementPdf({ ...statement, totals: [], capturedCents: 0, refundedCents: 0, netCents: 0 })).toBeResolved();
  });
});
