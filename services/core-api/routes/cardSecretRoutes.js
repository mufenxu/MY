const express = require('express');
const router = express.Router();

const controller = require('../controllers/cardSecretController');
const { verifyToken } = require('../middleware/auth');
const authorize = require('../middleware/authorize');
const { cardSecretExportLimiter, publicCardVerifyLimiter } = require('../middleware/rateLimit');

// 免登录验卡：/course 站点在提交前确认「卡可用、平台对、还剩几次」。
// 这是本文件唯一的匿名入口，必须放在 verifyToken 之前。
router.post('/verify', publicCardVerifyLimiter, controller.verifyPublic);

// 卡密属于资金侧数据，整组只对管理员开放。
router.use(verifyToken, authorize('admin', 'super_admin'));

// =============== 批次 ===============
router.post('/batches', controller.createBatch);
router.get('/batches', controller.listBatches);
router.get('/batches/:batchId', controller.getBatchDetail);
// 明文导出：限流 + confirm=true + 审计，三件缺一不可。
router.get('/batches/:batchId/export', cardSecretExportLimiter, controller.exportBatch);
router.post('/batches/:batchId/void', controller.voidBatch);

// =============== 单卡 ===============
router.get('/', controller.listCodes);
router.post('/:codeId/void', controller.voidCode);

module.exports = router;
