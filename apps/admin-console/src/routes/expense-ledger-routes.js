import { promisify } from 'node:util';
import { gzip, gunzip } from 'node:zlib';
import { BSON } from 'mongodb';
import contract from '../../../../packages/api-contract/index.cjs';

export const EXPENSE_LEDGER_PATH = '/api/platform/v1/expense-ledgers/me';
export const EXPENSE_ACCOUNTS_LEDGER_PATH = '/api/platform/v2/expense-ledgers/me';
export const EXPENSE_TRACKING_LEDGER_PATH = '/api/platform/v3/expense-ledgers/me';
export const EXPENSE_CATEGORY_LEDGER_PATH = '/api/platform/v4/expense-ledgers/me';
export const EXPENSE_LEDGER_PATHS = [
  EXPENSE_LEDGER_PATH, EXPENSE_ACCOUNTS_LEDGER_PATH, EXPENSE_TRACKING_LEDGER_PATH, EXPENSE_CATEGORY_LEDGER_PATH,
];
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

function ledgerSettings(settings, version) {
  const hasAccounts = version >= 3;
  const hasSubcategories = version >= 5;
  const settingsFields = ['categories', 'templates', 'recurring', 'budgets', 'skippedBills', 'budgetWarnings'];
  const categoryFields = ['id', 'name', 'archived'];
  if (hasSubcategories) categoryFields.push('parentId');
  if (hasAccounts) settingsFields.push('accounts');
  if (version >= 4) settingsFields.push('tracking');
  if (!fields(settings, settingsFields)
    || !list(settings.categories, (row) => fields(row, categoryFields)
      && (defaultCategories.includes(row.id) || matches(row.id, stableId))
      && text(row.name, 30) && row.name.trim() && typeof row.archived === 'boolean'
      && (row.id !== 'Other' || !row.archived))
    || !unique(settings.categories, (row) => row.id)) return false;

  if (hasSubcategories) {
    const roots = new Set([...defaultCategories, ...settings.categories.filter((row) => row.parentId === null)
      .map((row) => row.id)]);
    if (!settings.categories.every((row) => row.parentId === null
      || (!defaultCategories.includes(row.id) && roots.has(row.parentId)))) return false;
  }
  const categories = new Set([...defaultCategories, ...settings.categories.map(({ id }) => id)]);
  const rows = hasAccounts ? settings.accounts : [];
  if (!list(rows, (row) => fields(row, ['id', 'name', 'type', 'openingDate', 'openingBalanceCents', 'archived'])
    && matches(row.id, stableId) && text(row.name, 30) && row.name.trim()
    && accountTypes.includes(row.type) && date(row.openingDate) && typeof row.archived === 'boolean'
    && Number.isSafeInteger(row.openingBalanceCents) && Math.abs(row.openingBalanceCents) <= maxCents)
    || !unique(rows, (row) => row.id)) return false;
  const accounts = new Map(rows.map((row) => [row.id, row]));
  if (version === 3 && accounts.size === 0) return false;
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

function validTracking(tracking, entries, accounts) {
  if (!fields(tracking, ['tags', 'receivables', 'creditBills', 'balanceChecks'])) return false;
  const seenPayments = new Set();
  return list(tracking.tags, (row) => fields(row, ['expenseId', 'tags']) && entries.has(row.expenseId)
    && list(row.tags, (tag) => text(tag, 20) && tag.trim() === tag && tag.length > 0 && !/[，,]/.test(tag))
    && row.tags.length > 0 && row.tags.length <= 10 && unique(row.tags, (tag) => tag))
    && unique(tracking.tags, (row) => row.expenseId)
    && list(tracking.receivables, (row) => {
      if (!fields(row, ['expenseId', 'kind', 'expectedCents', 'note'])) return false;
      const expense = entries.get(row.expenseId);
      return expense?.kind === 'Spending' && amount(row.expectedCents) && row.expectedCents <= expense.amountCents
        && ['Reimbursement', 'Advance'].includes(row.kind) && text(row.note, 80);
    })
    && unique(tracking.receivables, (row) => row.expenseId)
    && list(tracking.creditBills, (row) => fields(row,
      ['id', 'accountId', 'statementDate', 'dueDate', 'amountCents', 'reminderDays', 'paymentIds'])
      && matches(row.id, stableId) && accounts.get(row.accountId)?.type === 'CreditCard'
      && date(row.statementDate) && date(row.dueDate) && row.dueDate >= row.statementDate && amount(row.amountCents)
      && (row.reminderDays === null || (Number.isInteger(row.reminderDays) && row.reminderDays >= 0 && row.reminderDays <= 30))
      && list(row.paymentIds, (id) => {
        const payment = entries.get(id);
        if (seenPayments.has(id) || payment?.kind !== 'Transfer' || payment.targetAccountId !== row.accountId
          || payment.date < row.statementDate) return false;
        seenPayments.add(id);
        return true;
      }))
    && unique(tracking.creditBills, (row) => row.id)
    && unique(tracking.creditBills, (row) => row.accountId + ':' + row.statementDate)
    && list(tracking.balanceChecks, (row) => fields(row, ['accountId', 'date', 'actualCents'])
      && accounts.has(row.accountId) && date(row.date) && row.date >= accounts.get(row.accountId).openingDate
      && Number.isSafeInteger(row.actualCents) && Math.abs(row.actualCents) <= maxCents)
    && unique(tracking.balanceChecks, (row) => row.accountId + ':' + row.date.slice(0, 7));
}

function validLedger(ledger, maximumVersion) {
  if (!fields(ledger, ['format', 'version', 'expenses', 'settings'])
    || ledger.format !== 'my-expense-ledger'
    || !Number.isInteger(ledger.version) || ledger.version < 2 || ledger.version > maximumVersion) return false;
  const hasAccounts = ledger.version >= 3;
  const settings = ledgerSettings(ledger.settings, ledger.version);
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
  return ledger.version < 4 || (ledger.version >= 5 && ledger.settings.tracking === null)
    || validTracking(ledger.settings.tracking,
    new Map(ledger.expenses.map((row) => [row.id, row])), accounts);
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
  const maximumVersion = (req) => Number(req.path.split('/')[3].slice(1)) + 1;
  app.get(EXPENSE_LEDGER_PATHS, async (req, res) => {
    if (!collection) return fail(req, res, 'SERVICE_UNAVAILABLE');
    const current = await collection.findOne({ _id: req.consoleUser.username }, { promoteBuffers: true });
    if (current?.formatVersion > maximumVersion(req)) return fail(req, res, 'EXPENSE_LEDGER_UPGRADE_REQUIRED');
    const ledger = current
      ? JSON.parse(await gunzipLedger(current.ledger, { maxOutputLength: EXPENSE_LEDGER_BYTES }))
      : null;
    return res.json({ ok: true, data: { revision: current?.revision ?? 0, ledger, migrations: current?.migrations ?? [] } });
  });

  app.put(EXPENSE_LEDGER_PATHS, requireConsoleRequest, async (req, res) => {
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
    const maxVersion = maximumVersion(req);
    if (current?.formatVersion > maxVersion || current?.formatVersion > input.ledger?.version) {
      return fail(req, res, 'EXPENSE_LEDGER_UPGRADE_REQUIRED');
    }
    if (!validLedger(input.ledger, maxVersion)) return fail(req, res, 'VALIDATION_FAILED', 'body.ledger');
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
