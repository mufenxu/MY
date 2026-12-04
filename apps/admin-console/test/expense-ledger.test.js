import test from 'node:test';
import assert from 'node:assert/strict';
import { BSON } from 'mongodb';
import { createApp } from '../src/app.js';
import { createMemoryAuthStore } from '../src/auth-store.js';
import { createPasswordHash, createSessionRegistry, SESSION_COOKIE_NAME } from '../src/auth.js';
import { loadConfig } from '../src/config.js';
import { withFetchServer } from '../test-support/fetch-server.js';

const path = '/api/platform/v1/expense-ledgers/me';
const accountPath = '/api/platform/v2/expense-ledgers/me';
const trackingPath = '/api/platform/v3/expense-ledgers/me';
const migrationId = 'e'.repeat(32);
const entry = {
  id: 'a'.repeat(32), date: '2026-11-01', amountCents: 2500, category: 'Food',
  note: '午饭', payment: '', kind: 'Spending', parent: null, source: null,
};
const ledger = (expenses) => ({
  format: 'my-expense-ledger', version: 2, expenses,
  settings: { categories: [], templates: [], recurring: [], budgets: [], skippedBills: [], budgetWarnings: false },
});

test('expense ledgers persist per account with atomic revisions and idempotent legacy migration', async () => {
  const sessionSecret = 's'.repeat(32);
  const encryptionKey = Buffer.alloc(32, 7).toString('base64url');
  const passwordHash = await createPasswordHash('expense-test-password', Buffer.alloc(16, 8));
  const authStore = createMemoryAuthStore({
    encryptionKey, bootstrap: { username: 'alice', passwordHash, role: 'super_admin' },
  });
  await authStore.createAccount({ username: 'bob', passwordHash, role: 'viewer' });
  const sessionRegistry = createSessionRegistry({ secret: sessionSecret });
  const tokens = {
    alice: sessionRegistry.issue({ username: 'alice', role: 'super_admin', ttlHours: 1 }),
    bob: sessionRegistry.issue({ username: 'bob', role: 'viewer', ttlHours: 1 }),
  };
  const documents = new Map();
  const collection = {
    async findOne({ _id }, { promoteBuffers } = {}) {
      const document = documents.get(_id);
      return document ? BSON.deserialize(document, { promoteBuffers }) : null;
    },
    async insertOne(document) {
      if (documents.has(document._id)) throw Object.assign(new Error('Duplicate key'), { code: 11000 });
      documents.set(document._id, BSON.serialize(document));
    },
    async replaceOne({ _id, revision }, document) {
      const current = documents.get(_id);
      if (!current || BSON.deserialize(current).revision !== revision) return { matchedCount: 0 };
      documents.set(_id, BSON.serialize(document));
      return { matchedCount: 1 };
    },
  };
  const config = { ...loadConfig({ NODE_ENV: 'development' }), sessionSecret, authDisabled: false, requireMfa: false };
  const mongoClient = { db: () => ({ collection: () => collection }) };
  const server = () => createApp({ config, authStore, sessionRegistry, mongoClient });
  const request = (origin, user, body, route = path) => fetch(origin + route, {
    method: body ? 'PUT' : 'GET',
    headers: {
      ...(user ? { Cookie: `${SESSION_COOKIE_NAME}=${tokens[user]}` } : {}),
      'Content-Type': 'application/json',
      'X-Platform-Request': 'console',
    },
    body: body && JSON.stringify(body),
  });

  await withFetchServer(server(), async (origin) => {
    assert.equal((await request(origin)).status, 401);
    assert.deepEqual((await (await request(origin, 'alice')).json()).data, {
      revision: 0, ledger: null, migrations: [],
    });
    const migrated = { revision: 0, ledger: ledger([entry]), migrationId };
    const result = await request(origin, 'alice', migrated);
    assert.equal(result.status, 200);
    assert.deepEqual((await result.json()).data, { revision: 1, migrations: [migrationId] });
    const invalid = await request(origin, 'alice', {
      revision: 1, ledger: ledger([{ ...entry, date: '2026-02-30' }]),
    });
    assert.equal(invalid.status, 400);
    const writes = await Promise.all([
      request(origin, 'alice', { revision: 1, ledger: ledger([]) }),
      request(origin, 'alice', { revision: 1, ledger: ledger([]) }),
    ]);
    assert.deepEqual(writes.map(({ status }) => status).sort(), [200, 409]);
    await Promise.all(writes.map((response) => response.json()));
    assert.equal((await request(origin, 'alice', migrated)).status, 409);
    assert.equal((await request(origin, 'alice', { ...migrated, revision: 2 })).status, 409);
    assert.equal((await (await request(origin, 'bob')).json()).data.ledger, null);
    assert.equal((await request(origin, 'bob', { revision: 0, ledger: ledger([entry]) })).status, 200);
  });

  await withFetchServer(server(), async (origin) => {
    const alice = await request(origin, 'alice');
    assert.equal(alice.headers.get('cache-control'), 'no-store');
    assert.deepEqual((await alice.json()).data, { revision: 2, ledger: ledger([]), migrations: [migrationId] });
    assert.deepEqual((await (await request(origin, 'bob')).json()).data.ledger, ledger([entry]));
  });

  await withFetchServer(server(), async (origin) => {
    const read = await request(origin, 'bob', undefined, accountPath);
    assert.equal(read.status, 200);
    assert.deepEqual((await read.json()).data.ledger, ledger([entry]));
    const wallet = { id: 'b'.repeat(32), name: '微信零钱', type: 'Wallet', openingDate: '2026-11-01',
      openingBalanceCents: 10000, archived: false };
    const bank = { ...wallet, id: 'c'.repeat(32), name: '储蓄卡', type: 'DebitCard' };
    const transfer = { id: 'd'.repeat(32), date: '2026-11-01', amountCents: 1500, category: 'Other', note: '',
      payment: '', kind: 'Transfer', parent: null, source: null, accountId: wallet.id, targetAccountId: bank.id };
    const versionThree = {
      ...ledger([transfer, { ...entry, accountId: null, targetAccountId: null }]), version: 3,
      settings: { ...ledger([]).settings, accounts: [wallet, bank] },
    };
    const body = { revision: 1, ledger: versionThree };
    const sameAccount = { ...body, ledger: { ...versionThree, expenses: [{ ...transfer, targetAccountId: wallet.id }] } };
    assert.equal((await request(origin, 'bob', sameAccount, accountPath)).status, 400);
    assert.equal((await request(origin, 'bob', body, accountPath)).status, 200);
    assert.equal((await request(origin, 'bob')).status, 426);
    const downgrade = { revision: 2, ledger: ledger([entry]) };
    assert.equal((await request(origin, 'bob', downgrade)).status, 426);
    assert.equal((await request(origin, 'bob', downgrade, accountPath)).status, 426);
    assert.deepEqual((await (await request(origin, 'bob', undefined, accountPath)).json()).data.ledger, versionThree);
    assert.deepEqual((await (await request(origin, 'alice')).json()).data.ledger, ledger([]));

    const trackingRead = await request(origin, 'bob', undefined, trackingPath);
    assert.equal(trackingRead.status, 200);
    assert.deepEqual((await trackingRead.json()).data.ledger, versionThree);
    const card = { ...bank, type: 'CreditCard' };
    const versionFour = {
      ...versionThree,
      version: 4,
      settings: {
        ...versionThree.settings,
        accounts: [wallet, card],
        tracking: {
          tags: [{ expenseId: entry.id, tags: ['旅行'] }],
          receivables: [{ expenseId: entry.id, kind: 'Advance', expectedCents: 1500, note: '朋友' }],
          creditBills: [{ id: 'f'.repeat(32), accountId: card.id, statementDate: '2026-11-01',
            dueDate: '2026-11-20', amountCents: 2000, reminderDays: 3, paymentIds: [transfer.id] }],
          balanceChecks: [{ accountId: wallet.id, date: '2026-11-30', actualCents: 8500 }],
        },
      },
    };
    const invalidTracking = structuredClone(versionFour);
    invalidTracking.settings.tracking.creditBills[0].paymentIds = [entry.id];
    assert.equal((await request(origin, 'bob', { revision: 2, ledger: invalidTracking }, trackingPath)).status, 400);
    assert.equal((await request(origin, 'bob', { revision: 2, ledger: versionFour }, trackingPath)).status, 200);
    assert.equal((await request(origin, 'bob', undefined, accountPath)).status, 426);
    assert.equal((await request(origin, 'bob', { revision: 3, ledger: versionThree }, trackingPath)).status, 426);
    assert.deepEqual((await (await request(origin, 'bob', undefined, trackingPath)).json()).data.ledger, versionFour);
  });
});
