import { Injectable, inject, signal } from '@angular/core';
import { HttpInterceptorFn } from '@angular/common/http';
import Keycloak from 'keycloak-js';
import { from, switchMap } from 'rxjs';

export const GATEWAY = 'http://localhost:9999';

@Injectable({ providedIn: 'root' })
export class CreditAuth {
  private readonly keycloak = new Keycloak({ url: 'http://localhost:8080', realm: 'ebank', clientId: 'ebank-angular' });
  readonly connected = signal(false);
  readonly unavailable = signal(false);

  async init() {
    try {
      // A fresh visit without an IdP session remains on the landing page.
      this.connected.set(await this.keycloak.init({ pkceMethod: 'S256', checkLoginIframe: false }));
      this.keycloak.onAuthLogout = () => this.connected.set(false);
    } catch {
      this.unavailable.set(true);
    }
  }

  login() { return this.keycloak.login({ redirectUri: `${location.origin}/credits` }); }
  logout() { return this.keycloak.logout({ redirectUri: `${location.origin}/credits` }); }
  has(role: string) { return this.connected() && this.keycloak.hasRealmRole(role); }

  async token() {
    try {
      await this.keycloak.updateToken(30);
      if (this.keycloak.token) return this.keycloak.token;
    } catch {
      this.keycloak.clearToken();
    }
    this.connected.set(false);
    throw new Error('Session expirée');
  }
}

export const creditTokenInterceptor: HttpInterceptorFn = (request, next) => {
  if (!request.url.startsWith(`${GATEWAY}/api/credit/`) && request.url !== `${GATEWAY}/api/notifications`)
    return next(request);
  const auth = inject(CreditAuth);
  return from(auth.token()).pipe(switchMap(token => next(request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }))));
};
