const mongoose = require('mongoose');

/**
 * 次数额度账户。
 *
 * 一个用户在一个网课分类下一条记录。没有钱包、没有余额，
 * P0 只有「可用 / 冻结 / 已用」三个计数器。
 */
const courseQuotaSchema = new mongoose.Schema({
    userId: { type: String, required: true },
    categoryId: { type: String, required: true },
    availableTimes: { type: Number, default: 0, min: 0 },
    heldTimes: { type: Number, default: 0, min: 0 },
    usedTimes: { type: Number, default: 0, min: 0 },
    updatedAt: { type: Number, default: Date.now }
}, { versionKey: false });

// 所有扣减都以 (userId, categoryId) 为条件做原子更新，唯一索引同时防止重复开户。
courseQuotaSchema.index({ userId: 1, categoryId: 1 }, { unique: true });

courseQuotaSchema.pre('save', function touchUpdatedAt() {
    this.updatedAt = Date.now();
});

module.exports = mongoose.model('CourseQuota', courseQuotaSchema);
