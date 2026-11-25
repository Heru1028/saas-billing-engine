import { CommonModule } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import {
  ApiService,
  MemberDto,
  Plan,
  PlanCode,
  Role,
  SubscriptionDto,
  UsageSummaryDto,
  WebhookEventDto,
} from './core/api.service';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './app.component.html',
})
export class AppComponent implements OnInit {
  readonly api = inject(ApiService);

  readonly activeTab = signal<'usage' | 'billing' | 'team' | 'webhooks'>('usage');
  readonly authMode = signal<'login' | 'register'>('register');
  readonly errorMsg = signal<string | null>(null);
  readonly toastMsg = signal<string | null>(null);

  // Auth form fields
  email = '';
  password = '';
  fullName = '';
  organizationName = '';

  // Team invite form
  inviteEmail = '';
  inviteName = '';
  inviteRole: Role = 'MEMBER';

  // Dashboard data
  readonly plans = signal<Plan[]>([]);
  readonly subscription = signal<SubscriptionDto | null>(null);
  readonly usage = signal<UsageSummaryDto | null>(null);
  readonly members = signal<MemberDto[]>([]);
  readonly webhooks = signal<WebhookEventDto[]>([]);

  private lastSimulatedEventId = 'evt_demo_' + Date.now();

  readonly usagePercent = computed(() => {
    const u = this.usage();
    if (!u || u.monthlyLimit === 0) return 0;
    return Math.min(100, Math.round((u.usedEvents / u.monthlyLimit) * 100));
  });

  ngOnInit(): void {
    if (this.api.user()) {
      this.refreshAll();
    }
  }

  submitAuth(): void {
    this.errorMsg.set(null);
    const req$ =
      this.authMode() === 'register'
        ? this.api.register({
            email: this.email,
            password: this.password,
            fullName: this.fullName,
            organizationName: this.organizationName,
          })
        : this.api.login({ email: this.email, password: this.password });

    req$.subscribe({
      next: (res) => {
        this.api.setSession(res);
        this.refreshAll();
      },
      error: (err) => this.errorMsg.set(err.error?.message || 'Authentication failed'),
    });
  }

  onTenantChange(orgId: string): void {
    this.api.switchTenant(orgId);
    this.refreshAll();
  }

  refreshAll(): void {
    this.api.getPlans().subscribe((p) => this.plans.set(p));
    this.api.getSubscription().subscribe((s) => this.subscription.set(s));
    this.api.getUsageSummary().subscribe((u) => this.usage.set(u));
    this.api.listMembers().subscribe((m) => this.members.set(m));
    this.api.listWebhooks().subscribe((w) => this.webhooks.set(w));
  }

  simulateUsage(quantity: number, reuseLastId = false): void {
    this.errorMsg.set(null);
    if (!reuseLastId) {
      this.lastSimulatedEventId = 'evt_demo_' + Date.now() + '_' + Math.floor(Math.random() * 1000);
    }
    this.api.recordUsage(this.lastSimulatedEventId, 'api_calls', quantity).subscribe({
      next: (summary) => {
        this.usage.set(summary);
        this.showToast(
          summary.deduplicated
            ? `Idempotent hit: ${this.lastSimulatedEventId} was already counted.`
            : `Recorded +${quantity} events (${this.lastSimulatedEventId}).`
        );
      },
      error: (err) => this.errorMsg.set(err.error?.message || 'Failed to record usage'),
    });
  }

  upgradePlan(planCode: PlanCode): void {
    this.errorMsg.set(null);
    this.api.createCheckoutSession(planCode).subscribe({
      next: (res) => {
        if (res.mode === 'STRIPE') {
          window.location.href = res.url;
        } else {
          this.showToast(`Simulated upgrade to ${planCode} complete!`);
          this.refreshAll();
        }
      },
      error: (err) => this.errorMsg.set(err.error?.message || 'Checkout failed'),
    });
  }

  openPortal(): void {
    this.api.createPortalSession().subscribe({
      next: (res) => {
        if (res.mode === 'STRIPE') {
          window.location.href = res.url;
        } else {
          this.showToast('Stripe Customer Portal (Simulator mode — add STRIPE_SECRET_KEY for live portal)');
        }
      },
      error: (err) => this.errorMsg.set(err.error?.message || 'Portal failed'),
    });
  }

  inviteMember(): void {
    this.errorMsg.set(null);
    this.api.addMember({ email: this.inviteEmail, fullName: this.inviteName, role: this.inviteRole }).subscribe({
      next: () => {
        this.inviteEmail = '';
        this.inviteName = '';
        this.showToast('Member added to organization');
        this.api.listMembers().subscribe((m) => this.members.set(m));
      },
      error: (err) => this.errorMsg.set(err.error?.message || 'Could not add member'),
    });
  }

  changeRole(membershipId: string, role: Role): void {
    this.api.updateMemberRole(membershipId, role).subscribe({
      next: () => {
        this.showToast('Member role updated');
        this.api.listMembers().subscribe((m) => this.members.set(m));
      },
      error: (err) => this.errorMsg.set(err.error?.message || 'Could not update role'),
    });
  }

  triggerWebhook(eventType: string, forceFail = false): void {
    this.api.simulateWebhook(eventType, undefined, forceFail).subscribe({
      next: () => {
        this.showToast(`Webhook ${eventType} processed`);
        this.refreshAll();
      },
      error: (err) => this.errorMsg.set(err.error?.message || 'Webhook failed'),
    });
  }

  replayWebhook(id: string): void {
    this.api.replayWebhook(id).subscribe({
      next: () => {
        this.showToast('Webhook replayed');
        this.refreshAll();
      },
      error: (err) => this.errorMsg.set(err.error?.message || 'Replay failed'),
    });
  }

  private showToast(msg: string): void {
    this.toastMsg.set(msg);
    setTimeout(() => this.toastMsg.set(null), 4000);
  }
}
