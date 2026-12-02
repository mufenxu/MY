const mongoose = require('mongoose');

/**
 * 卡密批次。
 *
 * 独立成表而不是给卡密加个字符串字段，是为了「整批作废 / 整批导出 / 整批对账」。
 * 没有批次，印错一批、代理私吞一批都没法一次性处置。
 */
const cardSecretBatchSchema = new mongoose.Schema({
    batchId: { type: String, required: true, unique: true },
    name: { type: String, required: true },
    categoryId: { type: String, required: true },
    categoryName: { type: String, default: '' },
    totalTimes: { type: Number, required: true, min: 1 },
    count: { type: Number, required: true, min: 1 },
    // 仅用于记录这批卡的面值合计，不参与扣费计算（P0 不接支付）。
    amountCents: { type: Number, default: 0, min: 0 },
    status: { type: String, enum: ['active', 'voided'], default: 'active' },
    expiresAt: { type: Number, default: null },
    remark: { type: String, default: '' },
    createdBy: { type: String, default: '' },
    createdAt: { type: Number, default: Date.now },
    voidedBy: { type: String, default: null },
    voidedAt: { type: Number, default: null }
}, { versionKey: false });

cardSecretBatchSchema.index({ createdAt: -1 });
cardSecretBatchSchema.index({ status: 1, createdAt: -1 });

module.exports = mongoose.model('CardSecretBatch', cardSecretBatchSchema);
