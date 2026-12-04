import { promisify } from 'node:util';
import { gzip, gunzip } from 'node:zlib';
import { BSON } from 'mongodb';
import contract from '../../../../packages/api-contract/index.cjs';

export const EXPENSE_LEDGER_PATH = '/api/platform/v1/expense-ledgers/me';
export const EXPENSE_ACCOUNTS_LEDGER_PATH = '/api/platform/v2/expense-ledgers/me';
export const EXPENSE_LEDGER_BYTES = 16 * 1024 * 1024;
const gzipLedger = promisify(gzip);
const gunzipLedger = promisify(gunzip);
const stableId = /^[0-9a-f]{32}$/;
const recurringKey = /^recurring:[0-9a-f]{32}:\d{4}-\d{2}-\d{2}$/;
const sourceKey = /^(?:wechat|alipay):[0-9a-f]{64}$/;
const defaultCategories = ['Food', 'Transport', 'Shopping', 'Daily', 'Entertainment', 'Other'];
const accountTypes = ['Cash', 'DebitCard', 'Wallet', 'CreditCard'];
const returnKinds = ['Refund', 'Reimbursement'];
const accountOnlyKinds = ['Transfer', 'BalanceIncrease', 'BalanceDecrease'];
const maxCents = 99_999_999_999;

const text = (value, max) => typeof value === 'string' && value.length <= max;
const matches = (value, pattern) => typeof value === 'string' && pattern.test(value);
const amount = (value) => Number.isSafeInteger(value) && value > 0 && value <= maxCents;
const fields = (value, keys) => value && typeof value === 'object'
  && !Array.isArray(value) && Object.keys(value).length === keys.length
  && keys.every((key) => Object.hasOwn(value, key));
const list = (values, valid) => Array.isArray(values) && values.every(valid);
const unique = (values, key) => new Set(values.map(key)).size === values.length;

function date(value) {
  if (!matches(value, /^\d{4}-\d{2}-\d{2}$/) || value.startsWith('0000')) return false;
  const parsed = new Date(value);
  return Number.isFinite(parsed.getTime()) && parsed.toISOString().slice(0, 10) === value;
}

function ledgerSettings(settings, hasAccounts) {
  const settingsFields = ['categories', 'templates', 'recurring', 'budgets', 'skippedBills', 'budgetWarnings'];
  if (hasAccounts) settingsFields.push('accounts');
  if (!fields(settings, settingsFields)
    || !list(settings.categories, (row) => fields(row, ['id', 'name', 'archived'])
      && (defaultCategories.includes(row.id) || matches(row.id, stableId))
      && text(row.name, 30) && row.name.trim() && typeof row.archived === 'boolean'
      && (row.id !== 'Other' || !row.archived))
    || !unique(settings.categories, (row) => row.id)) return false;

  const categories = new Set([...defaultCategories, ...settings.categories.map(({ id }) => id)]);
  const rows = hasAccounts ? settings.accounts : [];
  if (!list(rows, (row) => fields(row, ['id', 'name', 'type', 'openingDate', 'openingBalanceCents', 'archived'])
    && matches(row.id, stableId) && text(row.name, 30) && row.name.trim()
    && accountTypes.includes(row.type) && date(row.openingDate) && typeof row.archived === 'boolean'
    && Number.isSafeInteger(row.openingBalanceCents) && Math.abs(row.openingBalanceCents) <= maxCents)
    || !unique(rows, (row) => row.id)) return false;
  const accounts = new Map(rows.map((row) => [row.id, row]));
  if (hasAccounts && accounts.size === 0) return false;
  const preset = (row) => matches(row.id, stableId) && text(row.name, 30) && row.name.trim()
    && amount(row.amountCents) && categories.has(row.category) && text(row.payment, 60) && text(row.note, 200)
    && (!hasAccounts || row.accountId === null || accounts.has(row.accountId));
  const presetFields = ['id', 'name', 'amountCents', 'category', 'payment', 'note'];
  if (hasAccounts) presetFields.push('accountId');
  return list(settings.templates, (row) => fields(row, presetFields) && preset(row))
    && unique(settings.templates, (row) => row.id)
    && list(settings.recurring, (row) => fields(row, [...presetFields, 'startsOn', 'frequency', 'enabled'])
      && preset(row) && date(row.startsOn) && ['Weekly', 'Monthly', 'Yearly'].includes(row.frequency)
      && typeof row.enabled === 'boolean')
    && unique(settings.recurring, (row) => row.id)
    && list(settings.budgets, (row) => fields(row, ['month', 'category', 'amountCents'])
      && matches(row.month, /^\d{4}-(0[1-9]|1[0-2])$/) && !row.month.startsWith('0000')
      && (row.category === null || categories.has(row.category)) && amount(row.amountCents))
    && unique(settings.budgets, (row) => row.month + ':' + row.category)
    && list(settings.skippedBills, (key) => matches(key, recurringKey))
    && typeof settings.budgetWarnings === 'boolean'
    && { categories, accounts };
}

function validEntryAccounts(row, accounts) {
  if (row.accountId !== null && !accounts.has(row.accountId)) return false;
  if (row.kind === 'Transfer') {
    const from = accounts.get(row.accountId);
    const to = accounts.get(row.targetAccountId);
    return from && to && from.id !== to.id && row.date >= from.openingDate && row.date >= to.openingDate;
  }
  if (row.targetAccountId !== null) return false;
  if (row.kind === 'Income') return accounts.has(row.accountId);
  if (!accountOnlyKinds.includes(row.kind)) return true;
  const account = accounts.get(row.accountId);
  return account && row.date >= account.openingDate;
}

function validLedger(ledger, legacy) {
  if (!fields(ledger, ['format', 'version', 'expenses', 'settings'])
    || ledger.format !== 'my-expense-ledger' || (ledger.version !== 2 && (legacy || ledger.version !== 3))) return false;
  const hasAccounts = ledger.version === 3;
  const settings = ledgerSettings(ledger.settings, hasAccounts);
  if (!settings) return false;
  const { categories, accounts } = settings;
  const entryFields = ['id', 'date', 'amountCents', 'category', 'note', 'payment', 'kind', 'parent', 'source'];
  if (hasAccounts) entryFields.push('accountId', 'targetAccountId');
  if (!list(ledger.expenses, (row) =>
    fields(row, entryFields)
      && matches(row.id, stableId) && date(row.date) && amount(row.amountCents)
      && categories.has(row.category) && text(row.note, 200) && text(row.payment, 60)
      && (!hasAccounts || validEntryAccounts(row, accounts))
      && (row.kind === 'Spending'
        ? row.parent === null && (row.source === null || matches(row.source, sourceKey) || matches(row.source, recurringKey))
        : row.source === null && (returnKinds.includes(row.kind)
          ? matches(row.parent, stableId)
          : hasAccounts && (row.kind === 'Income' || accountOnlyKinds.includes(row.kind))
            && row.parent === null && row.category === 'Other' && row.payment === ''))
  ) || !unique(ledger.expenses, (row) => row.id)
    || !unique(ledger.expenses.filter((row) => row.source !== null), (row) => row.source)) return false;

  const spending = new Map(ledger.expenses.filter((row) => row.kind === 'Spending').map((row) => [row.id, row]));
  const returned = new Map();
  for (const row of ledger.expenses) {
    if (!returnKinds.includes(row.kind)) continue;
    const original = spending.get(row.parent);
    const total = (returned.get(row.parent) || 0) + row.amountCents;
    if (!original || row.date < original.date || total > original.amountCents
      || row.category !== original.category || row.payment !== original.payment) return false;
    returned.set(row.parent, total);
  }
  return true;
}

function fail(req, res, code, field) {
  const message = contract.messageFor(code);
  return res.status(contract.httpStatusFor(code)).json({
    ok: false, success: false, code, error: message, message, requestId: req.requestId,
    ...(field ? { details: [{ field, message }] } : {}),
  });
}

export function registerExpenseLedgerRoutes(app, { mongoClient, requireConsoleRequest }) {
  const collection = mongoClient?.db(process.env.PLATFORM_MONGODB_DATABASE || 'platform_app').collection('expense_ledgers');
  const paths = [EXPENSE_LEDGER_PATH, EXPENSE_ACCOUNTS_LEDGER_PATH];
  const isLegacy = (req) => req.path.split('/')[3]?.toLowerCase() === 'v1';
  app.get(paths, async (req, res) => {
    if (!collection) return fail(req, res, 'SERVICE_UNAVAILABLE');
    const current = await collection.findOne({ _id: req.consoleUser.username }, { promoteBuffers: true });
    if (current?.formatVersion === 3 && isLegacy(req)) return fail(req, res, 'EXPENSE_LEDGER_UPGRADE_REQUIRED');
    const ledger = current
      ? JSON.parse(await gunzipLedger(current.ledger, { maxOutputLength: EXPENSE_LEDGER_BYTES }))
      : null;
    return res.json({ ok: true, data: { revision: current?.revision ?? 0, ledger, migrations: current?.migrations ?? [] } });
  });

  app.put(paths, requireConsoleRequest, async (req, res) => {
    if (!collection) return fail(req, res, 'SERVICE_UNAVAILABLE');
    if (Object.keys(req.query).length) return fail(req, res, 'VALIDATION_FAILED', 'query');
    const input = req.body;
    const migrationId = input?.migrationId;
    const keys = migrationId === undefined ? ['revision', 'ledger'] : ['revision', 'ledger', 'migrationId'];
    if (!fields(input, keys) || !Number.isSafeInteger(input.revision)
      || input.revision < 0 || input.revision >= Number.MAX_SAFE_INTEGER
      || (migrationId !== undefined && !matches(migrationId, stableId))) {
      return fail(req, res, 'VALIDATION_FAILED', 'body');
    }
    const _id = req.consoleUser.username;
    const current = await collection.findOne({ _id }, { projection: { revision: 1, migrations: 1, formatVersion: 1 } });
    const legacy = isLegacy(req);
    if (current?.formatVersion === 3 && (legacy || input.ledger?.version !== 3)) {
      return fail(req, res, 'EXPENSE_LEDGER_UPGRADE_REQUIRED');
    }
    if (!validLedger(input.ledger, legacy)) return fail(req, res, 'VALIDATION_FAILED', 'body.ledger');
    const migrations = current?.migrations ?? [];
    if ((current?.revision ?? 0) !== input.revision || migrations.includes(migrationId)) {
      return fail(req, res, 'CONFLICT');
    }
    const json = JSON.stringify(input.ledger);
    if (Buffer.byteLength(json) > EXPENSE_LEDGER_BYTES) return fail(req, res, 'PAYLOAD_TOO_LARGE');
    // Keep the existing backup size limit while reserving BSON space for the revision and migration receipts.
    const next = {
      _id,
      revision: input.revision + 1,
      formatVersion: input.ledger.version,
      ledger: await gzipLedger(json),
      migrations: migrationId ? [...migrations, migrationId] : migrations,
      updatedAt: new Date(),
    };
    if (BSON.calculateObjectSize(next) > EXPENSE_LEDGER_BYTES) return fail(req, res, 'PAYLOAD_TOO_LARGE');
    if (current) {
      const result = await collection.replaceOne({ _id, revision: input.revision }, next);
      if (!result.matchedCount) return fail(req, res, 'CONFLICT');
    } else {
      try {
        await collection.insertOne(next);
      } catch (error) {
        if (error?.code === 11000) return fail(req, res, 'CONFLICT');
        throw error;
      }
    }
    return res.json({ ok: true, data: { revision: next.revision, migrations: next.migrations } });
  });
}
