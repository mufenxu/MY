import crypto from 'node:crypto';

// In-memory stand-in for the slice of MongoDB the portal's auth and audit stores use. Uniqueness
// follows the real database: only `_id` and indexes declared with `unique: true` reject duplicates,
// so code that forgets to declare an index behaves here exactly as it would in production. Anything
// this stand-in does not model throws instead of silently matching nothing.

const UPDATE_OPERATORS = new Set(['$set', '$setOnInsert', '$inc', '$unset']);

function isOperatorObject(value) {
  return Boolean(value) && typeof value === 'object' && !Array.isArray(value) && !(value instanceof Date)
    && Object.keys(value).length > 0 && Object.keys(value).every((key) => key.startsWith('$'));
}

function matchesOperator(actual, operator, operand) {
  switch (operator) {
    case '$exists': return (actual !== undefined) === operand;
    case '$lt': return actual !== undefined && actual !== null && actual < operand;
    case '$gt': return actual !== undefined && actual !== null && actual > operand;
    case '$ne': return actual !== operand;
    // A missing field compares as null, as it does in MongoDB.
    case '$nin': return !operand.includes(actual ?? null);
    default: throw new Error(`Query operator ${operator} is not modelled by the test collection.`);
  }
}

function matches(row, query) {
  return Object.entries(query).every(([field, expected]) => {
    if (field === '$or') return expected.some((branch) => matches(row, branch));
    if (field.startsWith('$') || field.includes('.')) {
      throw new Error(`Query field ${field} is not modelled by the test collection.`);
    }
    const actual = row[field];
    if (isOperatorObject(expected)) {
      return Object.entries(expected).every(([operator, operand]) => matchesOperator(actual, operator, operand));
    }
    return Array.isArray(actual) ? actual.includes(expected) : actual === expected;
  });
}

export function createMemoryCollection(name = 'collection') {
  const rows = [];
  const uniqueIndexes = [['_id']];
  // A missing field is indexed as null, so two documents without it collide as they do in MongoDB.
  const indexKey = (row, fields) => JSON.stringify(fields.map((field) => row[field] ?? null));

  function duplicateKey(fields) {
    return Object.assign(
      new Error(`E11000 duplicate key error collection: ${name} index: ${fields.join('_1_')}_1`),
      { code: 11000 },
    );
  }

  function assertUnique(candidate, others) {
    for (const fields of uniqueIndexes) {
      const key = indexKey(candidate, fields);
      if (others.some((row) => indexKey(row, fields) === key)) throw duplicateKey(fields);
    }
  }

  async function insertOne(document) {
    const row = structuredClone(document);
    row._id ??= crypto.randomUUID();
    assertUnique(row, rows);
    rows.push(row);
    return { insertedId: row._id };
  }

  return {
    async createIndex(keys, options = {}) {
      if (!options.unique) return;
      const fields = Object.keys(keys);
      const seen = new Set();
      for (const row of rows) {
        const key = indexKey(row, fields);
        if (seen.has(key)) throw duplicateKey(fields);
        seen.add(key);
      }
      uniqueIndexes.push(fields);
    },
    insertOne,
    find(query = {}) {
      return { toArray: async () => rows.filter((row) => matches(row, query)).map((row) => structuredClone(row)) };
    },
    async findOne(query = {}) {
      const row = rows.find((candidate) => matches(candidate, query));
      return row ? structuredClone(row) : null;
    },
    async findOneAndDelete(query) {
      const index = rows.findIndex((candidate) => matches(candidate, query));
      return index < 0 ? null : rows.splice(index, 1)[0];
    },
    async deleteMany(query = {}) {
      let deletedCount = 0;
      for (let index = rows.length - 1; index >= 0; index -= 1) {
        if (!matches(rows[index], query)) continue;
        rows.splice(index, 1);
        deletedCount += 1;
      }
      return { deletedCount };
    },
    async updateOne(query, update, { upsert = false } = {}) {
      const unsupported = Array.isArray(update) ? ['pipeline'] : Object.keys(update).filter((key) => !UPDATE_OPERATORS.has(key));
      if (unsupported.length > 0) throw new Error(`Update ${unsupported.join(', ')} is not modelled by the test collection.`);
      const row = rows.find((candidate) => matches(candidate, query));
      if (!row) {
        if (!upsert) return { matchedCount: 0, modifiedCount: 0, upsertedCount: 0 };
        const equality = Object.fromEntries(Object.entries(query)
          .filter(([field, value]) => !field.startsWith('$') && !isOperatorObject(value)));
        await insertOne({ ...equality, ...update.$setOnInsert, ...update.$set });
        return { matchedCount: 0, modifiedCount: 0, upsertedCount: 1 };
      }
      const next = { ...row, ...structuredClone(update.$set ?? {}) };
      for (const [field, amount] of Object.entries(update.$inc ?? {})) next[field] = (next[field] ?? 0) + amount;
      for (const field of Object.keys(update.$unset ?? {})) delete next[field];
      assertUnique(next, rows.filter((other) => other !== row));
      rows[rows.indexOf(row)] = next;
      return { matchedCount: 1, modifiedCount: 1, upsertedCount: 0 };
    },
    async updateMany(query) {
      if (rows.some((row) => matches(row, query))) {
        throw new Error('updateMany over matching documents is not modelled by the test collection.');
      }
      return { matchedCount: 0, modifiedCount: 0 };
    },
  };
}

export function createMemoryMongoClient() {
  const collections = new Map();
  const collection = (name) => {
    if (!collections.has(name)) collections.set(name, createMemoryCollection(name));
    return collections.get(name);
  };
  return { collection, db: () => ({ collection, command: async () => ({ ok: 1 }) }) };
}
