export function HealthBadge({ health }: { health: string }) {
  const normalized = (health || 'unknown').toLowerCase();
  return <span className={`badge badge-${normalized}`}>{normalized.toUpperCase()}</span>;
}

export function SeverityBadge({ severity }: { severity: string }) {
  const normalized = (severity || 'unknown').toLowerCase();
  return <span className={`badge badge-sev-${normalized}`}>{severity.toUpperCase()}</span>;
}

export function StatusBadge({ status }: { status: string }) {
  const normalized = (status || 'unknown').toLowerCase();
  return <span className={`badge badge-status-${normalized}`}>{status.toLowerCase()}</span>;
}
