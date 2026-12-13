import assert from 'node:assert/strict';
import test from 'node:test';
import { inspectTopology, loadWorkspaceInputs } from "./check-service-topology.mjs";

test('workspace topology matches the canonical contract', () => {
  assert.deepEqual(inspectTopology(loadWorkspaceInputs()), []);
});

test('topology inspection rejects direct service exposure and legacy runtime domains', () => {
  const inputs = loadWorkspaceInputs();
  inputs.topology.services.find((service) => service.id === 'campus').internalUrl = 'http://platform-api:22100';
  inputs.ciWorkflow = inputs.ciWorkflow.replace(
    'http://127.0.0.1:22100/api/iot/api/ready',
    'http://127.0.0.1:22102/api/ready',
  );
  inputs.runtimeSources['services/core-api/routes/iot.js'] += '\nconst legacy = "https://mqttapi.pxyb.cn";\n';
  const errors = inspectTopology(inputs);
  assert.ok(
    errors.some((error) => error.includes('production Compose exposes a host port')),
    errors.join('\n'),
  );
  assert.ok(errors.some((error) => error.includes('legacy public domain')), errors.join('\n'));
  assert.ok(errors.some((error) => error.includes('CI IoT readiness smoke')), errors.join('\n'));
  assert.ok(errors.some((error) => error.includes('production-forbidden IoT host port')), errors.join('\n'));
});

test('topology inspection validates internalCalls targets, auth modes and notify caller allowlist', () => {
  const inputs = loadWorkspaceInputs();
  inputs.topology.internalCalls.push({ caller: 'unknown-svc', target: 'missing-target', auth: 'plain' });
  inputs.topology.internalCalls.push({ caller: 'rogue-service', target: 'notify', auth: 'signed-hmac' });
  const errors = inspectTopology(inputs);
  assert.ok(errors.some((error) => error.includes('missing-target')), errors.join('\n'));
  assert.ok(errors.some((error) => error.includes('unsupported auth')), errors.join('\n'));
  assert.ok(errors.some((error) => error.includes('rogue-service')), errors.join('\n'));
});
