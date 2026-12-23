import { NavLink, Route, Routes } from 'react-router-dom';
import { ServicesPage } from './pages/ServicesPage';
import { ServiceDetailPage } from './pages/ServiceDetailPage';
import { IncidentsPage } from './pages/IncidentsPage';
import { IncidentDetailPage } from './pages/IncidentDetailPage';
import { ErrorsPage } from './pages/ErrorsPage';
import { ErrorDetailPage } from './pages/ErrorDetailPage';
import { AlertsPage } from './pages/AlertsPage';
import { grafanaBaseUrl } from './grafana';

export default function App() {
  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="brand">
          <span className="brand-mark">◈</span>
          <span>Observability &amp; Incident</span>
        </div>
        <nav className="nav">
          <NavLink to="/" end>Services</NavLink>
          <NavLink to="/incidents">Incidents</NavLink>
          <NavLink to="/errors">Errors</NavLink>
          <NavLink to="/alerts">Alerts</NavLink>
          <a href={grafanaBaseUrl} target="_blank" rel="noreferrer">Grafana ↗</a>
        </nav>
      </header>
      <main className="content">
        <Routes>
          <Route path="/" element={<ServicesPage />} />
          <Route path="/services/:id" element={<ServiceDetailPage />} />
          <Route path="/incidents" element={<IncidentsPage />} />
          <Route path="/incidents/:id" element={<IncidentDetailPage />} />
          <Route path="/errors" element={<ErrorsPage />} />
          <Route path="/errors/:fingerprint" element={<ErrorDetailPage />} />
          <Route path="/alerts" element={<AlertsPage />} />
          <Route path="*" element={<div className="empty">Page not found.</div>} />
        </Routes>
      </main>
      <footer className="footer muted small">
        Sample application telemetry flows to Prometheus, Loki and Tempo; incidents live in PostgreSQL.
      </footer>
    </div>
  );
}
