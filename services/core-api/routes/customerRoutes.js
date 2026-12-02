const express = require('express');
const router = express.Router();

const controller = require('../controllers/customerController');
const { verifyToken } = require('../middleware/auth');
const { customerAuthLimiter, customerRedeemLimiter } = require('../middleware/rateLimit');

// 这两个是匿名入口，靠限流 + 卡密本身防刷；不复用 /api/auth/login 的管理员开关。
router.post('/auth/card-activations', customerAuthLimiter, controller.activateWithCard);
router.post('/auth/sessions', customerAuthLimiter, controller.login);

// 以下需要登录态（Bearer token）
router.get('/course-quotas', verifyToken, controller.listQuotas);
router.post('/course-quotas/redemptions', verifyToken, customerRedeemLimiter, controller.redeemCode);

module.exports = router;
