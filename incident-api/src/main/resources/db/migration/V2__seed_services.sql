INSERT INTO services (id, name, environment, description)
VALUES
  ('11111111-1111-1111-1111-111111111111', 'gateway', 'local', 'Public API gateway service'),
  ('22222222-2222-2222-2222-222222222222', 'inventory', 'local', 'Inventory downstream service')
ON CONFLICT (name) DO NOTHING;
