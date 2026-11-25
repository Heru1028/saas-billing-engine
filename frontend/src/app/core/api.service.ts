import { HttpInterceptorFn } from '@angular/common/http';
import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';

export type Role = 'OWNER' | 'ADMIN' | 'MEMBER' | 'BILLING_VIEWER';
export type PlanCode = 'FREE' | 'PRO' | 'ENTERPRISE';

export interface OrgMembership {
  organizationId: string;
  organizationName: string;
  slug: string;
  role: Role;
}

export interface AuthResponse {
  token: string;
  userId: string;
  email: string;
  fullName: string;
  organizations: OrgMembership[];
}

export interface Plan {
  id: string;
  code: PlanCode;
  name: string;
  monthlyPriceCents: number;
  monthlyEventLimit: number;
}

export interface SubscriptionDto {
  organizationId: string;
  planCode: PlanCode;
  planName: string;
  monthlyPriceCents: number;
  monthlyEventLimit: number;
  status: 'ACTIVE' | 'PAST_DUE' | 'GRACE_PERIOD' | 'CANCELED';
  gracePeriodEndsAt: string | null;
  currentPeriodEnd: string;
  stripeConfigured: boolean;
}

export interface UsageEventDto {
  id: string;
  eventId: string;
  metricName: string;
  quantity: number;
  recordedAt: string;
}

export interface UsageSummaryDto {
  planCode: PlanCode;
  subscriptionStatus: string;
  usedEvents: number;
  monthlyLimit: number;
  remainingEvents: number;
  deduplicated: boolean;
  recentEvents: UsageEventDto[];
}

export interface MemberDto {
  membershipId: string;
  userId: string;
  email: string;
  fullName: string;
  role: Role;
}

export interface WebhookEventDto {
  id: string;
  stripeEventId: string;
  eventType: string;
  status: 'PENDING' | 'PROCESSED' | 'FAILED' | 'DEAD_LETTER';
  retryCount: number;
  lastError: string | null;
  createdAt: string;
  processedAt: string | null;
}

export const tenantAuthInterceptor: HttpInterceptorFn = (req, next) => {
  const token = localStorage.getItem('sbe_token');
  const tenantId = localStorage.getItem('sbe_tenant_id');
  let headers = req.headers;
  if (token) {
    headers = headers.set('Authorization', `Bearer ${token}`);
  }
  if (tenantId) {
    headers = headers.set('X-Tenant-Id', tenantId);
  }
  return next(req.clone({ headers }));
};

@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);
  private readonly base = '/api';

  readonly user = signal<AuthResponse | null>(this.loadStoredAuth());
  readonly activeTenantId = signal<string | null>(localStorage.getItem('sbe_tenant_id'));

  private loadStoredAuth(): AuthResponse | null {
    const raw = localStorage.getItem('sbe_user');
    return raw ? JSON.parse(raw) : null;
  }

  setSession(auth: AuthResponse): void {
    localStorage.setItem('sbe_token', auth.token);
    localStorage.setItem('sbe_user', JSON.stringify(auth));
    const firstOrg = auth.organizations[0]?.organizationId ?? null;
    if (firstOrg) {
      localStorage.setItem('sbe_tenant_id', firstOrg);
      this.activeTenantId.set(firstOrg);
    }
    this.user.set(auth);
  }

  switchTenant(orgId: string): void {
    localStorage.setItem('sbe_tenant_id', orgId);
    this.activeTenantId.set(orgId);
  }

  logout(): void {
    localStorage.removeItem('sbe_token');
    localStorage.removeItem('sbe_user');
    localStorage.removeItem('sbe_tenant_id');
    this.user.set(null);
    this.activeTenantId.set(null);
  }

  register(payload: { email: string; password: string; fullName: string; organizationName: string }) {
    return this.http.post<AuthResponse>(`${this.base}/auth/register`, payload);
  }

  login(payload: { email: string; password: string }) {
    return this.http.post<AuthResponse>(`${this.base}/auth/login`, payload);
  }

  getPlans() {
    return this.http.get<Plan[]>(`${this.base}/plans`);
  }

  getSubscription() {
    return this.http.get<SubscriptionDto>(`${this.base}/billing/subscription`);
  }

  createCheckoutSession(planCode: PlanCode) {
    return this.http.post<{ mode: string; url: string }>(`${this.base}/billing/checkout-session`, { planCode });
  }

  createPortalSession() {
    return this.http.post<{ mode: string; url: string }>(`${this.base}/billing/portal-session`, {});
  }

  getUsageSummary() {
    return this.http.get<UsageSummaryDto>(`${this.base}/usage/summary`);
  }

  recordUsage(eventId: string, metricName: string, quantity: number) {
    return this.http.post<UsageSummaryDto>(`${this.base}/usage/events`, { eventId, metricName, quantity });
  }

  listMembers() {
    return this.http.get<MemberDto[]>(`${this.base}/team/members`);
  }

  addMember(payload: { email: string; fullName: string; role: Role }) {
    return this.http.post<MemberDto>(`${this.base}/team/members`, payload);
  }

  updateMemberRole(membershipId: string, role: Role) {
    return this.http.patch<MemberDto>(`${this.base}/team/members/${membershipId}`, { role });
  }

  listWebhooks() {
    return this.http.get<WebhookEventDto[]>(`${this.base}/admin/webhooks`);
  }

  simulateWebhook(eventType: string, planCode?: string, forceFail = false) {
    return this.http.post(`${this.base}/admin/webhooks/simulate`, { eventType, planCode, forceFail });
  }

  replayWebhook(id: string) {
    return this.http.post(`${this.base}/admin/webhooks/${id}/replay`, {});
  }
}
