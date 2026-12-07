import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { AvatarPreset, CurrentUser } from './auth-api';
import { PublicProfile } from './models';

/**
 * Member profiles: anyone's public profile, and the signed-in member's name, bio, interests and avatar.
 * Every change answers with the updated account.
 */
@Injectable({ providedIn: 'root' })
export class ProfileApi {
  private readonly http = inject(HttpClient);

  /** 400 with field errors for a blank or too long name. */
  changeDisplayName(displayName: string): Observable<CurrentUser> {
    return this.http.patch<CurrentUser>('/api/me/profile', { displayName });
  }

  /** Empty bio or interests clear them; 400 with field errors for a too long bio, a link, or not 5 to 8 known tags. */
  changeAbout(displayName: string, bio: string, interests: string[]): Observable<CurrentUser> {
    return this.http.patch<CurrentUser>('/api/me/profile', { displayName, bio, interests });
  }

  /** Public; 404 for a deleted or unknown member, 400 for an id that is not a UUID. */
  publicProfile(id: string): Observable<PublicProfile> {
    return this.http.get<PublicProfile>(`/api/users/${encodeURIComponent(id)}`);
  }

  /** Also removes an uploaded picture, so the preset shows. */
  choosePreset(preset: AvatarPreset): Observable<CurrentUser> {
    return this.http.put<CurrentUser>('/api/me/avatar/preset', { preset });
  }

  /** 400 when the file is not a JPEG, PNG or WebP image, 413 above 5 MB, 429 after too many uploads, 503 when uploads are off. */
  uploadAvatar(file: File): Observable<CurrentUser> {
    const body = new FormData();
    body.append('file', file);
    return this.http.post<CurrentUser>('/api/me/avatar', body);
  }

  /** Back to the preset; without an upload nothing changes. */
  removeAvatar(): Observable<CurrentUser> {
    return this.http.delete<CurrentUser>('/api/me/avatar');
  }
}
