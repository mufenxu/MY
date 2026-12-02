const mongoose = require('mongoose');

/**
 * 卡密。
 *
 * 明文字段只存密文（codeCipher），核销只认指纹（codeHash）。
 * 之所以还留密文：卡要能重新导出（补印、发代理、客服核对），
 * 只存 hash 等于二次导出彻底做不到。
 */
const cardSecretSchema = new mongoose.Schema({
    codeHash: { type: String, required: true, unique: true },
    codeCipher: { type: String, required: true },
    codeSuffix: { type: String, default: '' },
    batchId: { type: String, required: true },
    categoryId: { type: String, required: true },
    categoryName: { type: String, default: '' },
    // 一张卡包含的次数，生成批次时设置（1 次卡 / 5 次卡 / 10 次卡）。
    totalTimes: { type: Number, required: true, min: 1 },
    // 免登录站点按次直扣时，每下单一次扣 1，订单失败再退回。
    // 整卡入账路径（/v1 核销）仍然是一次把 remainingTimes 清零。
    remainingTimes: { type: Number, required: true, min: 0 },
    // 已冻结（订单在队列里还没结算）的次数。
    // 判断「还能不能用」只看 remainingTimes，heldTimes 只用于结算与对账。
    heldTimes: { type: Number, default: 0, min: 0 },
    // 按冻结记录保存扣次和退款凭据，与计数器一并更新。
    orderHolds: { type: Map, of: String, select: false },
    status: {
        type: String,
        enum: ['unused', 'partially_used', 'used', 'void', 'expired'],
        default: 'unused'
    },
    expiresAt: { type: Number, default: null },
    note: { type: String, default: '' },
    createdBy: { type: String, default: '' },
    createdAt: { type: Number, default: Date.now },
    firstUsedBy: { type: String, default: null },
    firstUsedAt: { type: Number, default: null },
    // 按次直扣时刷新，整卡入账不写。客服排查「这张卡最后一次动是什么时候」用。
    lastUsedAt: { type: Number, default: null },
    voidedBy: { type: String, default: null },
    voidedAt: { type: Number, default: null }
}, { versionKey: false });

// 批次统计与后台筛选
cardSecretSchema.index({ batchId: 1, status: 1 });
cardSecretSchema.index({ createdAt: -1 });
// 客服按末 4 位反查
cardSecretSchema.index({ codeSuffix: 1, createdAt: -1 });

module.exports = mongoose.model('CardSecret', cardSecretSchema);
