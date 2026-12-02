const mongoose = require('mongoose');

/**
 * 按单结算凭据。
 *
 * worker 会重试，同一笔订单可能被反复结算。tradeNo 唯一索引保证
 * 每笔订单最多扣一次或退一次，重复调用直接返回首次结果。
 */
const quotaSettlementSchema = new mongoose.Schema({
    tradeNo: { type: String, required: true, unique: true },
    batchId: { type: String, required: true },
    userId: { type: String, required: true },
    categoryId: { type: String, required: true },
    outcome: { type: String, enum: ['committed', 'released'], required: true },
    // 凭据先落库、计数器后更新。applied=false 表示「记了账但没动额度」，
    // 进程在两步之间退出时由对账任务补做。
    applied: { type: Boolean, default: false },
    appliedAt: { type: Number, default: null },
    // 对账租约，语义同 CardRedemption.reconcilingAt
    reconcilingAt: { type: Number, default: null },
    // 对账时发现的异常（例如额度计数器对不上），留痕给运营排查
    note: { type: String, default: '' },
    createdAt: { type: Number, default: Date.now }
}, { versionKey: false });

quotaSettlementSchema.index({ batchId: 1 });
// 对账任务扫的是「凭据已落、额度没动」，按 applied + createdAt 走索引
quotaSettlementSchema.index({ applied: 1, createdAt: 1 });

module.exports = mongoose.model('QuotaSettlement', quotaSettlementSchema);
