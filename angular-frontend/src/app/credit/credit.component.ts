import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { finalize, forkJoin } from 'rxjs';
import { CreditAuth, GATEWAY } from './credit-auth';

type Status = 'PENDING' | 'ACCEPTED' | 'REFUSED';
interface CreditRequest {
  reference: string; amount: number; durationMonths: number; channel: 'ANGULAR' | 'TELEGRAM'; status: Status;
  submittedAt: string; decidedAt: string | null; reason: string | null;
}
interface Dashboard { pending: number; accepted: number; refused: number; averageDecisionSeconds: number | null; }
interface Notification { eventId: string; reference: string; status: Status; reason: string; occurredAt: string; }
interface LinkCode { code: string; expiresAt: string; }

@Component({
  selector: 'app-credit',
  imports: [FormsModule, DatePipe, DecimalPipe],
  templateUrl: './credit.component.html',
  styleUrl: './credit.component.css'
})
export class CreditComponent implements OnInit {
  readonly auth = inject(CreditAuth);
  private readonly http = inject(HttpClient);
  private readonly api = `${GATEWAY}/api/credit`;
  readonly requests = signal<CreditRequest[]>([]);
  readonly notifications = signal<Notification[]>([]);
  readonly dashboard = signal<Dashboard | null>(null);
  readonly link = signal<LinkCode | null>(null);
  readonly loading = signal(false);
  readonly saving = signal(false);
  readonly error = signal('');
  readonly notice = signal('');
  readonly labels: Record<Status, string> = { PENDING: 'En attente', ACCEPTED: 'Acceptée', REFUSED: 'Refusée' };
  amount: number | null = null;
  durationMonths: number | null = null;
  draft: { amount: number; durationMonths: number } | null = null;
  from = '';
  through = '';
  selected: CreditRequest | null = null;
  status: 'ACCEPTED' | 'REFUSED' = 'ACCEPTED';
  reason = '';

  ngOnInit() { this.refresh(); }

  clearDates() {
    this.from = '';
    this.through = '';
    this.refresh();
  }

  refresh() {
    if (!this.auth.connected()) return;
    this.error.set('');
    if (this.auth.has('advisor')) {
      if (this.from && this.through && this.from > this.through) {
        this.error.set('La date de fin doit suivre la date de début.');
        return;
      }
      const params: Record<string, string> = {};
      if (this.from) params['from'] = new Date(`${this.from}T00:00:00Z`).toISOString();
      if (this.through) params['until'] = new Date(Date.parse(`${this.through}T00:00:00Z`) + 86400000).toISOString();
      this.loading.set(true);
      forkJoin({ requests: this.http.get<CreditRequest[]>(`${this.api}/advisor/requests`, { params }),
        dashboard: this.http.get<Dashboard>(`${this.api}/advisor/dashboard`, { params }) })
        .pipe(finalize(() => this.loading.set(false))).subscribe({
          next: result => { this.requests.set(result.requests); this.dashboard.set(result.dashboard); },
          error: e => this.showError(e)
        });
    } else if (this.auth.has('client')) {
      this.loading.set(true);
      this.http.get<CreditRequest[]>(`${this.api}/client/requests`).pipe(finalize(() => this.loading.set(false)))
        .subscribe({ next: data => this.requests.set(data), error: e => this.showError(e) });
      this.http.get<Notification[]>(`${GATEWAY}/api/notifications`).subscribe({
        next: data => this.notifications.set(data), error: () => this.error.set('Notifications temporairement indisponibles.')
      });
    }
  }

  review() {
    const amount = this.amount, months = this.durationMonths;
    if (amount === null || months === null || amount < 1 || amount > 100000000 ||
        !/^\d+(\.\d{1,2})?$/.test(String(amount)) || !Number.isInteger(months) || months < 1 || months > 360) {
      this.error.set('Montant : 1 à 100 000 000 MAD (deux décimales maximum). Durée : 1 à 360 mois.');
      return;
    }
    this.error.set('');
    this.notice.set('');
    this.draft = { amount, durationMonths: months };
  }

  submit() {
    if (!this.draft || this.saving()) return;
    this.saving.set(true);
    this.http.post<CreditRequest>(`${this.api}/client/requests`, this.draft)
      .pipe(finalize(() => this.saving.set(false))).subscribe({
        next: request => {
          this.draft = null; this.amount = null; this.durationMonths = null;
          this.notice.set(`Demande enregistrée. Référence : ${request.reference}`);
          this.refresh();
        }, error: e => this.showError(e)
      });
  }

  issueLink() {
    this.error.set('');
    this.saving.set(true);
    this.http.post<LinkCode>(`${this.api}/client/telegram-link`, {}).pipe(finalize(() => this.saving.set(false)))
      .subscribe({ next: code => this.link.set(code), error: e => this.showError(e) });
  }

  choose(request: CreditRequest) {
    this.selected = request; this.reason = ''; this.status = 'ACCEPTED'; this.error.set(''); this.notice.set('');
  }

  decide() {
    if (!this.selected || !this.reason.trim() || this.saving()) return;
    this.saving.set(true);
    this.http.post<CreditRequest>(`${this.api}/advisor/requests/${this.selected.reference}/decision`,
      { status: this.status, reason: this.reason.trim() }).pipe(finalize(() => this.saving.set(false)))
      .subscribe({ next: () => { this.notice.set('Décision enregistrée.'); this.selected = null; this.refresh(); }, error: e => this.showError(e) });
  }

  private showError(error: unknown) {
    if (error instanceof HttpErrorResponse) {
      const message: Record<number, string> = { 400: 'Données ou période invalides.', 401: 'Session expirée.',
        403: 'Accès interdit.', 404: 'Demande introuvable.', 409: 'Cette demande a déjà été traitée.' };
      this.error.set(message[error.status] ?? 'Service indisponible. Réessayez.');
    } else this.error.set('Reconnectez-vous pour continuer.');
  }
}
