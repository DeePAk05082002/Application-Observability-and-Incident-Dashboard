import { FormEvent, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api } from '../api';
import type { IncidentEntity, ServiceSummary } from '../types';
import { SeverityBadge, StatusBadge } from '../components/HealthBadge';
import { formatTimestamp } from '../format';

const STATUSES = ['', 'detected', 'acknowledged', 'investigating', 'mitigated', 'resolved'];
const SEVERITIES = ['', 'INFO', 'WARNING', 'CRITICAL'];

export function IncidentsPage() {
  const navigate = useNavigate();
  const [incidents, setIncidents] = useState<IncidentEntity[]>([]);
  const [services, setServices] = useState<ServiceSummary[]>([]);
  const [status, setStatus] = useState('');
  const [severity, setSeverity] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [showCreate, setShowCreate] = useState(false);

  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [newSeverity, setNewSeverity] = useState('WARNING');
  const [serviceId, setServiceId] = useState('');
  const [traceIds, setTraceIds] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const load = () => {
    setLoading(true);
    api
      .incidents({ status: status || undefined, severity: severity || undefined })
      .then(setIncidents)
      .catch((err: Error) => setError(err.message))
      .finally(() => setLoading(false));
  };

  useEffect(load, [status, severity]);

  useEffect(() => {
    api
      .services()
      .then((result) => {
        setServices(result);
        if (result.length > 0) setServiceId((current) => current || result[0].id);
      })
      .catch(() => undefined);
  }, []);

  const serviceName = (id?: string | null) =>
    services.find((service) => service.id === id)?.name ?? '—';

  const handleCreate = async (event: FormEvent) => {
    event.preventDefault();
    if (!title.trim() || !serviceId) {
      setError('Title and service are required');
      return;
    }
    setSubmitting(true);
    setError(null);
    try {
      const created = await api.createIncident({
        title: title.trim(),
        description: description.trim() || undefined,
        severity: newSeverity,
        serviceId,
        traceIds: traceIds
          .split(',')
          .map((value) => value.trim())
          .filter(Boolean),
      });
      navigate(`/incidents/${created.incident.id}`);
    } catch (err) {
      setError((err as Error).message);
      setSubmitting(false);
    }
  };

  return (
    <section>
      <div className="page-header">
        <div>
          <h1>Incidents</h1>
          <p className="muted">Track detection, acknowledgement, investigation, mitigation and resolution.</p>
        </div>
        <button className="button" onClick={() => setShowCreate((value) => !value)}>
          {showCreate ? 'Close form' : 'New incident'}
        </button>
      </div>

      {error && <div className="alert error">{error}</div>}

      {showCreate && (
        <form className="card form-card" onSubmit={handleCreate}>
          <h2>Create incident manually</h2>
          <label>
            Title
            <input value={title} onChange={(event) => setTitle(event.target.value)} required />
          </label>
          <label>
            Description
            <textarea
              rows={3}
              value={description}
              onChange={(event) => setDescription(event.target.value)}
            />
          </label>
          <div className="form-row">
            <label>
              Severity
              <select value={newSeverity} onChange={(event) => setNewSeverity(event.target.value)}>
                {SEVERITIES.filter(Boolean).map((value) => (
                  <option key={value} value={value}>{value}</option>
                ))}
              </select>
            </label>
            <label>
              Service
              <select value={serviceId} onChange={(event) => setServiceId(event.target.value)}>
                {services.map((service) => (
                  <option key={service.id} value={service.id}>{service.name}</option>
                ))}
              </select>
            </label>
          </div>
          <label>
            Trace IDs (comma separated, optional)
            <input
              value={traceIds}
              onChange={(event) => setTraceIds(event.target.value)}
              placeholder="4bf92f3577b34da6a3ce929d0e0e4736"
            />
          </label>
          <div className="form-actions">
            <button className="button" type="submit" disabled={submitting}>
              {submitting ? 'Creating…' : 'Create incident'}
            </button>
          </div>
        </form>
      )}

      <div className="filters">
        <label>
          Status
          <select value={status} onChange={(event) => setStatus(event.target.value)}>
            {STATUSES.map((value) => (
              <option key={value} value={value}>{value ? value : 'all'}</option>
            ))}
          </select>
        </label>
        <label>
          Severity
          <select value={severity} onChange={(event) => setSeverity(event.target.value)}>
            {SEVERITIES.map((value) => (
              <option key={value} value={value}>{value || 'all'}</option>
            ))}
          </select>
        </label>
        <button className="button secondary" onClick={load}>Refresh</button>
      </div>

      {loading && <p>Loading incidents…</p>}
      {!loading && incidents.length === 0 && <div className="empty">No incidents match the filters.</div>}

      {!loading && incidents.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Title</th>
                <th>Service</th>
                <th>Severity</th>
                <th>Status</th>
                <th>Created</th>
                <th>Assigned to</th>
              </tr>
            </thead>
            <tbody>
              {incidents.map((incident) => (
                <tr key={incident.id}>
                  <td><Link to={`/incidents/${incident.id}`}>{incident.title}</Link></td>
                  <td>{serviceName(incident.serviceId)}</td>
                  <td><SeverityBadge severity={incident.severity} /></td>
                  <td><StatusBadge status={incident.status} /></td>
                  <td>{formatTimestamp(incident.createdAt)}</td>
                  <td>{incident.assignedTo ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
