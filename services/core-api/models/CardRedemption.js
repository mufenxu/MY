const mongoose = require('mongoose');

/**
 * 卡密核销流水。
 *
 * 这张表是核销幂等的唯一锚点，也是「卡已扣、额度没加上」时的补偿依据。
 * 没有它，网络重试会把一张卡充两次，或者出现用户付了卡却没到账。
 */
const cardRedemptionSchema = new mongoose.Schema({
    userId: { type: String, required: true },
    codeId: { type: mongoose.Schema.Types.ObjectId, ref: 'CardSecret', required: true },
    batchId: { type: String, default: '' },
    categoryId: { type: String, required: true },
    times: { type: Number, required: true, min: 1 },
    idempotencyKeyHash: { type: String, required: true, unique: true },
    // pending 只出现在「扣卡成功、加额度之前进程退出」这个极窄窗口里，
    // 由对账任务收尾；正常路径直接由 pending 走到 committed。
    status: {
        type: String,
        enum: ['pending', 'committed', 'failed'],
        default: 'pending'
    },
    failureCode: { type: String, default: '' },
    createdAt: { type: Number, default: Date.now },
    committedAt: { type: Number, default: null },
    // 对账租约：抢到这条记录的任务写当前时间，租约内其他任务拿不到。
    // 进程在加额度前后退出时，租约过期后由下一轮重试。
    reconcilingAt: { type: Number, default: null }
}, { versionKey: false });

cardRedemptionSchema.index({ userId: 1, createdAt: -1 });
cardRedemptionSchema.index({ status: 1, createdAt: 1 });

module.exports = mongoose.model('CardRedemption', cardRedemptionSchema);
