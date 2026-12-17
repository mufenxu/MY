import client from 'prom-client';

export function createMetrics({ serviceIds = [] } = {}) {
  const registry = new client.Registry();
  client.collectDefaultMetrics({ register: registry, prefix: 'my_platform_' });
  const requests = new client.Counter({
    name: 'my_platform_http_requests_total',
    help: 'HTTP requests handled by the platform portal.',
    labelNames: ['method', 'status'],
    registers: [registry],
  });
  const duration = new client.Histogram({
    name: 'my_platform_http_request_duration_seconds',
    help: 'HTTP request duration for the platform portal.',
    labelNames: ['method', 'status'],
    buckets: [0.01, 0.05, 0.1, 0.25, 0.5, 1, 2, 5],
    registers: [registry],
  });
  const proxyRequests = new client.Counter({
    name: 'my_platform_proxy_requests_total',
    help: 'Requests proxied by the platform gateway.',
    labelNames: ['service', 'outcome', 'status_class', 'error_kind'],
    registers: [registry],
  });
  const proxyDuration = new client.Histogram({
    name: 'my_platform_proxy_request_duration_seconds',
    help: 'Duration of requests proxied by the platform gateway.',
    labelNames: ['service', 'outcome'],
    buckets: [0.01, 0.05, 0.1, 0.25, 0.5, 1, 2, 5, 15, 30],
    registers: [registry],
  });
  const serviceHealth = new client.Gauge({
    name: 'my_platform_service_health',
    help: 'Current service health where 1 is healthy, 0.5 is degraded, and 0 is offline.',
    labelNames: ['service'],
    registers: [registry],
  });
  const serviceLatency = new client.Gauge({
    name: 'my_platform_service_healthcheck_latency_milliseconds',
    help: 'Latest service healthcheck latency in milliseconds.',
    labelNames: ['service'],
    registers: [registry],
  });
  const backupAge = new client.Gauge({
    name: 'my_platform_backup_age_hours',
    help: 'Age of the newest restorable backup in hours.',
    registers: [registry],
  });
  const openIncidents = new client.Gauge({
    name: 'my_platform_open_incidents',
    help: 'Number of open or acknowledged operations incidents.',
    registers: [registry],
  });
  const diskUsage = new client.Gauge({
    name: 'my_platform_disk_usage_percent',
    help: 'Platform filesystem usage percentage.',
    registers: [registry],
  });
  const clientExperienceEvents = new client.Counter({
    name: 'my_platform_client_experience_events_total',
    help: 'Privacy-safe client experience events reported by managed frontends.',
    labelNames: ['application', 'event', 'outcome'],
    registers: [registry],
  });
  const clientExperienceDuration = new client.Histogram({
    name: 'my_platform_client_experience_duration_seconds',
    help: 'Client-observed durations for supported experience events.',
    labelNames: ['application', 'event'],
    buckets: [0.1, 0.25, 0.5, 1, 2, 3, 5, 8, 15, 30],
    registers: [registry],
  });
  const allowedServiceIds = new Set(serviceIds);

  const authDuration = new client.Histogram({
    name: 'my_platform_auth_duration_seconds',
    help: 'Authentication operation duration by stage and outcome.',
    labelNames: ['stage', 'outcome'],
    buckets: [0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1, 2, 5, 10, 30, 60, 120],
    registers: [registry],
  });
  const lookups = new client.Counter({
    name: 'my_platform_session_cache_total',
    help: 'Session cache lookups by result.',
    labelNames: ['result'],
    registers: [registry],
  });
  const externalAuth = new Map();
  const authRoutes = new Map([
    ['/api/auth/login', 'password'], ['/api/auth/login/complete', 'second_factor'],
    ['/api/auth/passkey/verify', 'passkey'], ['/api/auth/qr/requests/:id/consume', 'qr'],
    ['/api/auth/native/refresh', 'refresh'], ['/api/auth/logout', 'logout'],
    ['/api/auth/reauth', 'reauth'], ['/api/auth/reauth/passkey/verify', 'reauth_passkey'],
    ['/api/security/sessions', 'revoke'], ['/api/security/sessions/:nonce', 'revoke'],
    ['/oauth/token', 'oauth_token'],
  ]);
  const totals = { attempts: 0, successes: 0, refreshes: 0, refreshFailures: 0, lookups: 0, hits: 0 };

  return {
    authSummary: () => ({ ...totals }),
    externalAuth,
    recordSessionLookup(result) {
      lookups.inc({ result });
      totals.lookups++;
      if (result === 'hit' || result === 'negative') totals.hits++;
    },
    recordAuthDuration(stage, outcome, seconds) {
      authDuration.observe({ stage, outcome }, seconds);
    },
    middleware(req, res, next) {
      const startedAt = process.hrtime.bigint();
      res.once('finish', () => {
        const labels = { method: req.method, status: String(res.statusCode) };
        requests.inc(labels);
        const seconds = Number(process.hrtime.bigint() - startedAt) / 1e9;
        duration.observe(labels, seconds);
        if (!['POST', 'DELETE'].includes(req.method)) return;
        const stage = authRoutes.get(req.route?.path);
        if (!stage) return;
        const outcome = res.statusCode >= 500 ? 'error' : res.statusCode === 429 ? 'limited'
          : res.statusCode >= 400 ? 'rejected' : res.statusCode === 202 ? 'challenge'
          : res.locals.revoked === false ? 'unconfirmed' : 'success';
        authDuration.observe({ stage, outcome }, seconds);
        if (stage === 'oauth_token' && res.locals.externalApplicationId) {
          externalAuth.set(res.locals.externalApplicationId, {
            success: outcome === 'success', occurredAt: new Date().toISOString(),
          });
        }
        if (['password', 'second_factor', 'passkey', 'qr'].includes(stage) && outcome !== 'challenge') {
          totals.attempts++;
          if (outcome === 'success') totals.successes++;
        }
        if (stage === 'refresh') {
          totals.refreshes++;
          if (outcome !== 'success') totals.refreshFailures++;
        }
      });
      next();
    },
    recordProxy({ service, outcome, statusClass, errorKind, durationMs }) {
      const labels = {
        service: ['core', 'exam', 'notify', 'campus', 'iot'].includes(service) ? service : 'other',
        outcome: outcome === 'error' ? 'error' : 'success',
        status_class: /^[1-5]xx$/.test(statusClass) ? statusClass : 'unknown',
        error_kind: ['none', 'timeout', 'connect', 'aborted', 'upstream', 'other'].includes(errorKind)
          ? errorKind
          : 'other',
      };
      proxyRequests.inc(labels);
      proxyDuration.observe(
        { service: labels.service, outcome: labels.outcome },
        Math.max(Number(durationMs) || 0, 0) / 1_000,
      );
    },
    recordServiceStatuses(services) {
      for (const service of services) {
        const id = allowedServiceIds.has(service.id) ? service.id : 'other';
        serviceHealth.set({ service: id }, { healthy: 1, degraded: 0.5, offline: 0, unmonitored: -1 }[service.state] ?? -1);
        if (Number.isFinite(service.latencyMs)) serviceLatency.set({ service: id }, service.latencyMs);
      }
    },
    recordBackupQuality(quality) {
      if (Number.isFinite(quality?.ageHours)) backupAge.set(quality.ageHours);
    },
    recordIncidentCount(value) {
      openIncidents.set(Math.max(Number(value) || 0, 0));
    },
    recordCapacity(capacity) {
      if (Number.isFinite(capacity?.usedPercent)) diskUsage.set(capacity.usedPercent);
    },
    recordClientExperience({ application, event, outcome, durationMs }) {
      const labels = {
        application: ['console', 'core-admin', 'exam-admin'].includes(application) ? application : 'other',
        event: ['page_load', 'route_change', 'ui_error', 'unhandled_error', 'unhandled_rejection', 'request_failure'].includes(event)
          ? event
          : 'other',
        outcome: ['ok', 'error', 'timeout', 'aborted'].includes(outcome) ? outcome : 'error',
      };
      clientExperienceEvents.inc(labels);
      if (Number.isFinite(durationMs) && durationMs >= 0) {
        clientExperienceDuration.observe(
          { application: labels.application, event: labels.event },
          Math.min(durationMs, 300_000) / 1_000,
        );
      }
    },
    contentType: registry.contentType,
    render: () => registry.metrics(),
  };
}
