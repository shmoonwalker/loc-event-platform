import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, map, of, switchMap, throwError } from 'rxjs';
import { AuthSession } from './auth-session';
import { SKIP_AUTH_REFRESH } from './auth-api';
import { needsAccount } from './auth-guard';

// These work with the refresh cookie, a password or an emailed link, not the access token. Spring
// answers 401 to an expired Bearer token even on permitAll endpoints, so sending it here would break them.
const WITHOUT_TOKEN = [
  '/api/auth/login',
  '/api/auth/refresh',
  '/api/auth/logout',
  '/api/auth/forgot-password',
  '/api/auth/reset-password',
];

/**
 * Adds the in-memory access token to our own API calls. On a 401 it refreshes once and retries the call.
 * When the refresh fails the session is over: on a public page the call is retried as a guest, on a page
 * that needs an account the visitor goes to the login page.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const session = inject(AuthSession);
  const router = inject(Router);
  const token = session.accessToken();
  // Only our own API gets the token: a call to any other site must never see it.
  if (!token || !req.url.startsWith('/api/') || WITHOUT_TOKEN.includes(req.url)) return next(req);

  return next(withToken(req, token)).pipe(
    catchError((err: HttpErrorResponse) => {
      if (err.status !== 401 || req.context.get(SKIP_AUTH_REFRESH) || isWrongPassword(err)) {
        return throwError(() => err);
      }
      return session.refresh().pipe(
        map((newToken) => withToken(req, newToken)),
        catchError(() => {
          if (!needsAccount(router.routerState.snapshot.root)) return of(req);
          void router.navigateByUrl(
            router.createUrlTree(['/login'], { queryParams: { returnUrl: router.url } }),
          );
          return throwError(() => err);
        }),
        switchMap((retry) => next(retry)),
      );
    }),
  );
};

// Account changes answer a wrong current password with 401 too; a refresh and retry would only spend
// another of the few attempts allowed. An expired token gets the title "Unauthorized" instead.
const isWrongPassword = (err: HttpErrorResponse) => err.error?.title === 'Invalid credentials';

const withToken = (req: HttpRequest<unknown>, token: string) =>
  req.clone({ setHeaders: { Authorization: `Bearer ${token}` } });
