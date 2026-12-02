const mongoose = require('mongoose');

/**
 * 下单冻结。
 *
 * 一次提交（一个 batch）对应一条冻结记录，按门数冻结。
 * batchId 唯一是下单侧幂等的锚点：重放同一个幂等键时不会重复扣次数。
 */
const quotaHoldSchema = new mongoose.Schema({
    userId: { type: String, required: true },
    categoryId: { type: String, required: true },
    batchId: { type: String, required: true, unique: true },
    times: { type: Number, required: true, min: 1 },
    status: {
        type: String,
        enum: ['pending', 'held', 'settled', 'failed'],
        default: 'pending'
    },
    orderTradeNos: { type: [String], default: [] },
    failureCode: { type: String, default: '' },
    createdAt: { type: Number, default: Date.now },
    settledAt: { type: Number, default: null },
    // 对账租约，语义同 CardRedemption.reconcilingAt
    reconcilingAt: { type: Number, default: null }
}, { versionKey: false });

quotaHoldSchema.index({ userId: 1, createdAt: -1 });
// 对账任务扫的是「卡在 pending 太久」的记录
quotaHoldSchema.index({ status: 1, createdAt: 1 });

module.exports = mongoose.model('QuotaHold', quotaHoldSchema);
