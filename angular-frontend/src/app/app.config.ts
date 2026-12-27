import { ApplicationConfig, inject, provideAppInitializer, provideZoneChangeDetection } from '@angular/core';
import { provideRouter } from '@angular/router';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideMarkdown } from 'ngx-markdown';

import { routes } from './app.routes';
import { loadingInterceptor } from './interceptors/loading.interceptor';
import { CreditAuth, creditTokenInterceptor } from './credit/credit-auth';

export const appConfig: ApplicationConfig = {
  providers: [
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(routes),
    provideHttpClient(withInterceptors([loadingInterceptor, creditTokenInterceptor])),
    provideAppInitializer(() => inject(CreditAuth).init()),
    provideMarkdown()
  ]
};
