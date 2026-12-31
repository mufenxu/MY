const crypto = require('node:crypto');

function conflict() {
  return Object.assign(new Error('记录已更新或正在投递，请刷新后再操作。'), { status: 409, code: 'CONFLICT' });
}

function createCenterStore({ db, protector, retentionDays, appRecipients }) {
  const settings = db?.collection('notification_center_settings');
  const records = db?.collection('notification_center_records');
  const memory = new Map();
  let localSettings;
  const decrypt = (row) => row && protector.decrypt(row.payload);
  const empty = () => ({ version: 0, channels: {}, rules: {}, contacts: [], groups: [] });
  return {
    async initialize() {
      if (records) await Promise.all([
        records.createIndex({ expiresAt: 1 }, { expireAfterSeconds: 0 }),
        records.createIndex({ createdAt: -1 }),
      ]);
    },
    async settings() {
      return decrypt(settings ? await settings.findOne({ _id: 'active' }) : localSettings) || empty();
    },
    async save(value) {
      const version = value.version + 1;
      const row = { version, payload: protector.encrypt({ ...value, version }) };
      if (settings) {
        try {
          const result = await settings.updateOne({ _id: 'active', version: value.version }, { $set: row }, { upsert: !value.version });
          if (!result.matchedCount && !result.upsertedCount) throw conflict();
        } catch (error) {
          if (error.code === 11000) throw conflict();
          throw error;
        }
      } else {
        if ((localSettings?.version || 0) !== value.version) throw conflict();
        localSettings = row;
      }
      return version;
    },
    async run(id, initial, perform) {
      const lease = crypto.randomUUID();
      const now = new Date();
      const claim = { lease, until: new Date(+now + 120000) };
      const seed = { createdAt: now, expiresAt: new Date(+now + retentionDays * 86400000) };
      let row;
      if (records) {
        try {
          row = await records.findOneAndUpdate({ _id: id, $or: [{ until: null }, { until: { $lte: now } }] },
            { $set: claim, $setOnInsert: seed }, { upsert: Boolean(initial), returnDocument: 'after' });
        } catch (error) {
          if (error.code === 11000) throw conflict();
          throw error;
        }
      } else {
        row = memory.get(id);
        if (row?.until > now) throw conflict();
        if (row || initial) {
          row = Object.assign(row || seed, claim);
          memory.set(id, row);
        }
      }
      if (!row) throw conflict();
      const record = row.payload ? decrypt(row) : initial;
      async function persist() {
        const change = { payload: protector.encrypt(record), until: new Date(Date.now() + 120000) };
        if (records) {
          const result = await records.updateOne({ _id: id, lease }, { $set: change });
          if (!result.matchedCount) throw conflict();
        } else {
          if (row.lease !== lease) throw conflict();
          Object.assign(row, change);
        }
      }
      try {
        if (!record) throw conflict();
        if (!row.payload) await persist();
        return await perform(record, persist);
      } finally {
        if (records) await records.updateOne({ _id: id, lease }, { $unset: { lease: '', until: '' } });
        else if (row.lease === lease) row.until = null;
      }
    },
    async recent(limit = 500) {
      const rows = records ? await records.find({ payload: { $exists: true } }).sort({ createdAt: -1 }).limit(limit).toArray()
        : [...memory.values()].filter((row) => row.payload && row.expiresAt > new Date()).reverse().slice(0, limit);
      const list = rows.map(decrypt);
      const ids = list.flatMap((item) => item.results.map((result) => result.notificationId).filter(Boolean));
      const reads = db ? await appRecipients.find({ messageId: { $in: ids }, readAt: { $ne: null } },
        { projection: { recipientId: 1, messageId: 1, readAt: 1 } }).toArray() : appRecipients.filter((r) => r.readAt);
      const read = new Map(reads.map((r) => [r.messageId + '/' + r.recipientId, r.readAt]));
      return list.map(({ id, createdAt, category, title, results, history, caller }) => ({
        id, createdAt, category, title, caller, history,
        results: results.map((r) => ({ ...r, readAt: read.get(r.notificationId + '/' + r.user) })),
      }));
    },
  };
}

module.exports = { createCenterStore };
