// TypeScript mirrors of the backend response records (nl.loc.backend.event.dto.response).
// Interfaces exist only at compile time: they describe the JSON, they do not validate it.

export type Place = 'PHYSICAL' | 'ONLINE';
export type RailMode = 'TONIGHT' | 'WEEKEND' | 'NEAR_YOU' | 'ONLINE';

export interface EventCard {
  id: string;
  title: string;
  startAt: string; // ISO instant, UTC
  endAt: string; // equals startAt when the event has no end
  place: Place;
  citySlug: string | null;
  cityName: string | null;
  venueName: string | null;
  imageUrl: string | null;

  /**
   * Category slug or label, when the payload includes one.
   * Omitted or blank means the image fallback uses the generic default.
   */
  category?: string | null;
  saved: boolean; // always false when signed out
}

export interface City {
  slug: string;
  name: string;
}

export interface EventRail {
  mode: RailMode;
  total: number;
  items: EventCard[];
  hasMore: boolean;
  /** Query parameters for GET /api/events that reproduce this rail ("See all"). */
  filters: Record<string, string>;
}

export interface HomeView {
  nearYouCity: City;
  rails: EventRail[];
}

export interface EventPage {
  page: number; // zero-based
  size: number;
  totalElements: number;
  totalPages: number;
  items: EventCard[];
}

export interface OrganizerInfo {
  id: string;
  name: string;
  description: string | null;
  site: string | null;
}

export interface Occurrence {
  startAt: string; // ISO instant, UTC
  endAt: string; // equals startAt when the event has no end
  sourceUrl: string | null; // ticket link for this date
  weather?: Weather | null; // this date's forecast; missing from older API versions
}

/** A forecast for one date. weatherCode is a WMO code. */
export interface Weather {
  forecastFetchedAt: string;
  forecastHour: string;
  temperatureCelsius: number | null;
  precipitationProbabilityPercent: number | null;
  windSpeedKmh: number | null;
  weatherCode: number | null;
}

/** The event page. Online events have null venue, address, city, coordinates and weather. */
export interface EventDetail {
  id: string;
  title: string;
  description: string | null; // plain text
  place: Place;
  sourceUrl: string | null;
  venueName: string | null;
  address: string | null;
  postalCode: string | null;
  citySlug: string | null;
  cityName: string | null;
  latitude: number | null;
  longitude: number | null;
  categories: FilterOption[];
  tags: FilterOption[];
  imageUrls: string[]; // the first is the main image
  organizers: OrganizerInfo[];
  occurrences: Occurrence[]; // soonest first, never empty
  weather: Weather | null; // the first date's forecast
  saved: boolean;
  saveCount: number;
  available: boolean; // false: withdrawn or over (only reachable through your saved events)
}

export interface OrganizerDetail {
  organizer: OrganizerInfo;
  events: EventPage;
  followed: boolean; // always false when signed out
}

/** value is sent to the API, label is shown to people. */
export interface FilterOption {
  value: string;
  label: string;
}

export interface FilterOptions {
  categories: FilterOption[];
  tags: FilterOption[];
  sorts: FilterOption[];
  datePresets: FilterOption[];
  places: FilterOption[];
  timezone: string;
  defaultPageSize: number;
  maxPageSize: number;
  maxQueryLength: number;
}

/** One row of GET /api/me/saved-events. */
export interface SavedEvent {
  event: EventCard;
  savedAt: string; // ISO instant, UTC
  available: boolean;
}

export interface SavedEventPage {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  items: SavedEvent[];
}

/** Who wrote a comment. A deleted account shows as "Deleted user" with a null avatarUrl. */
export interface CommentAuthor {
  /** The author's public profile (/users/:id); null for "Deleted user" and official admin replies. */
  id: string | null;
  displayName: string;
  /** An uploaded picture's absolute URL, or a preset path on this site such as /avatars/sun.svg. */
  avatarUrl: string | null;
}

/** A comment with its replies (one level: replies have no replies). */
export interface EventComment {
  id: string;
  author: CommentAuthor | null; // null when deleted
  body: string | null; // plain text; null when deleted
  official: boolean;
  deleted: boolean; // a deleted comment stays only to keep its replies in place
  mine: boolean; // always false when signed out
  createdAt: string; // ISO instant, UTC
  editedAt: string | null;
  replies: EventComment[]; // oldest first
}

/** One page of GET /api/events/{id}/comments: top-level comments, newest first. */
export interface CommentPage {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  items: EventComment[];
}

/** GET /api/users/{id}: what everyone can see of a member. */
export interface PublicProfile {
  displayName: string;
  avatarUrl: string;
  memberSince: string; // ISO instant, UTC
  bio: string | null;
  interests: string[]; // tag values, in the order picked
}
