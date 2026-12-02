// 锁定「一个错密码最多打上游一次」这条边界：
// 凭据被上游拒绝后，同账号剩余订单不再提交，同一组凭据在冷却期内也不再发起查询。
const test = require('node:test');
const assert = require('node:assert/strict');

process.env.CORE_JWT_SECRET = process.env.CORE_JWT_SECRET || 'course-order-credential-guard-secret';

const axios = require('axios');
const CourseCategory = require('../models/CourseCategory');
const CourseOrder = require('../models/CourseOrder');
const PlatformConfig = require('../models/PlatformConfig');
const courseOrderController = require('../controllers/courseOrderController');
const worker = require('../services/courseOrderSubmissionWorker');
const courseQuota = require('../services/courseQuota');
const mxPlatform = require('../utils/mxPlatform');
const credentialCooldown = require('../utils/credentialCooldown');
const { encrypt } = require('../utils/crypto');

function responseRecorder() {
    return {
        statusCode: 200,
        headers: {},
        setHeader(name, value) { this.headers[name.toLowerCase()] = String(value); },
        status(code) { this.statusCode = code; return this; },
        json(body) { this.body = body; return body; }
    };
}

function requestFor(body) {
    return {
        user: { _id: 'user-1' },
        body,
        get() { return undefined; }
    };
}

function credentialError(message = '账号密码错误，账号已被冻结') {
    const error = new Error(message);
    error.code = 'UPSTREAM_CREDENTIAL_REJECTED';
    error.outcomeUnknown = false;
    error.requestSent = true;
    error.credentialRejected = true;
    error.publicMessage = message;
    return error;
}

function stubFind(candidates) {
    return () => ({
        select() { return this; },
        sort() { return this; },
        limit() { return this; },
        lean: async () => candidates
    });
}

async function withUpstream({ config, post }, run) {
    const originalFindOne = PlatformConfig.findOne;
    const originalUpdateOne = PlatformConfig.updateOne;
    const originalPost = axios.post;
    PlatformConfig.findOne = async () => config;
    PlatformConfig.updateOne = async () => ({});
    axios.post = post;
    try {
        return await run();
    } finally {
        PlatformConfig.findOne = originalFindOne;
        PlatformConfig.updateOne = originalUpdateOne;
        axios.post = originalPost;
    }
}

test.beforeEach(() => credentialCooldown.reset());

test('凭据类上游文案被识别，课程与订单类提示不被误判', () => {
    const rejections = [
        { code: -1, msg: '账号或密码错误' },
        { code: -1, msg: '密码错误' },
        { code: -1, msg: '账号密码错误，账号已被冻结' },
        { code: -1, msg: '该账号已被锁定，请稍后再试' },
        { code: -1, msg: '登录失败，请检查账号密码' },
        { code: 0, msg: '密码不正确' },
        { code: 0, msg: '您输入的学习通密码有误' }
    ];
    for (const response of rejections) {
        assert.equal(mxPlatform.isCredentialRejection(response), true, response.msg);
    }

    const normal = [
        { code: 1, msg: '查询成功' },
        { code: -1, msg: '该账号下未查询到有效课程' },
        { code: -1, msg: '该账号已存在订单' },
        { code: -1, msg: '课程不存在' },
        { code: 0, id: '9001', msg: '账号密码错误' },
        null,
        []
    ];
    for (const response of normal) {
        assert.equal(mxPlatform.isCredentialRejection(response), false, JSON.stringify(response));
    }
});

test('提交时上游拒绝凭据，按「确定未受理」抛出而不是结果未知', async () => {
    const config = { url: 'https://upstream.example', uid: '1', secretKey: 'k' };
    const post = async () => ({ data: { code: -1, msg: '账号密码错误，账号已被冻结' } });

    await withUpstream({ config, post }, async () => {
        await assert.rejects(
            mxPlatform.submitOrder({
                category: { noun: '10', docking: 'mx' },
                user: 'account',
                pass: 'wrong-password',
                courseName: 'Course',
                clientTradeNo: 'WK1'
            }),
            (error) => {
                assert.equal(error.code, 'UPSTREAM_CREDENTIAL_REJECTED');
                assert.equal(error.outcomeUnknown, false);
                assert.equal(error.requestSent, true);
                assert.equal(error.credentialRejected, true);
                assert.match(error.publicMessage, /冻结/);
                return true;
            }
        );
    });
});

test('一条订单凭据被拒后，同账号剩余待提交订单直接收口且不再请求上游', async () => {
    const originalCategoryFind = CourseCategory.findById;
    const originalSubmit = mxPlatform.submitOrder;
    const originalOrderUpdate = CourseOrder.findOneAndUpdate;
    const originalUpdateMany = CourseOrder.updateMany;
    const originalFind = CourseOrder.find;
    const originalSettle = courseQuota.settleOrder;
    const updates = [];
    let submissions = 0;
    let filterSeen;

    CourseCategory.findById = async () => ({ noun: 'platform-1', docking: 'mx' });
    mxPlatform.submitOrder = async () => {
        submissions += 1;
        throw credentialError();
    };
    CourseOrder.findOneAndUpdate = async (_filter, update) => {
        updates.push(update.$set);
        return {};
    };
    CourseOrder.updateMany = async (filter) => {
        filterSeen = filter;
        return { modifiedCount: 2 };
    };
    // 收口时要把这批单的冻结次数逐单退回，这里用内存替身代替额度表。
    CourseOrder.find = () => ({
        select() { return this; },
        lean: async () => ([
            { _id: 'o1', tradeNo: 'WK1', batchId: 'batch-1', userId: 'user-1', categoryId: 'category-1' },
            { _id: 'o2', tradeNo: 'WK2', batchId: 'batch-1', userId: 'user-1', categoryId: 'category-1' }
        ])
    });
    courseQuota.settleOrder = async () => ({ applied: true });

    const order = {
        _id: 'order-1',
        tradeNo: 'WK1',
        batchId: 'batch-1',
        categoryId: 'category-1',
        school: 'School',
        account: 'account',
        password: encrypt('wrong-password'),
        courseId: 'course-1',
        courseName: 'Course',
        duration: 30
    };

    try {
        const outcome = await worker.processClaimedOrder(order);
        assert.equal(outcome, 'credential_rejected');
        assert.equal(submissions, 1);
        assert.equal(updates.at(-1).status, 'Failed');
        assert.match(updates.at(-1).remarks, /冻结/);
        // 同账号所有 Pending 一并收口，不限本批次：队列里其他批次也不能再打上游。
        assert.equal(filterSeen.account, 'account');
        assert.equal(filterSeen.status, 'Pending');
        assert.deepEqual(filterSeen._id.$in, ['o1', 'o2']);

        // 冷却已建立：同一账号同一密码再进来，直接失败，不再请求上游。
        const second = await worker.processClaimedOrder({
            ...order,
            _id: 'order-2',
            tradeNo: 'WK2'
        });
        assert.equal(second, 'credential_rejected');
        assert.equal(submissions, 1);
    } finally {
        CourseCategory.findById = originalCategoryFind;
        mxPlatform.submitOrder = originalSubmit;
        CourseOrder.findOneAndUpdate = originalOrderUpdate;
        CourseOrder.updateMany = originalUpdateMany;
        CourseOrder.find = originalFind;
        courseQuota.settleOrder = originalSettle;
    }
});

test('一次提交多门课：第一门因凭据被拒后，同账号剩下的课不再请求上游', async () => {
    const originalFind = CourseOrder.find;
    const originalUpdateMany = CourseOrder.updateMany;
    const originalOrderUpdate = CourseOrder.findOneAndUpdate;
    const originalCategoryFind = CourseCategory.findById;
    const originalSubmit = mxPlatform.submitOrder;

    const candidates = [
        { _id: 'o1', account: 'account' },
        { _id: 'o2', account: 'account' },
        { _id: 'o3', account: 'account' }
    ];
    const base = {
        batchId: 'batch-1',
        categoryId: 'category-1',
        school: 'School',
        password: encrypt('wrong-password'),
        courseName: 'Course',
        duration: 30
    };
    const orders = {
        o1: { _id: 'o1', tradeNo: 'WK1', account: 'account', courseId: 'c1', ...base },
        o2: { _id: 'o2', tradeNo: 'WK2', account: 'account', courseId: 'c2', ...base },
        o3: { _id: 'o3', tradeNo: 'WK3', account: 'account', courseId: 'c3', ...base }
    };

    CourseOrder.find = stubFind(candidates);
    CourseOrder.updateMany = async () => ({ modifiedCount: 2 });
    CourseOrder.findOneAndUpdate = async (filter) => {
        if (filter.status === 'Submitting') return {};
        return orders[filter._id] || null;
    };
    CourseCategory.findById = async () => ({ noun: 'platform-1', docking: 'mx' });

    let submissions = 0;
    mxPlatform.submitOrder = async () => {
        submissions += 1;
        throw credentialError();
    };

    try {
        const processed = await worker.drainOnce();
        assert.equal(processed, 3);
        assert.equal(submissions, 1, '勾了 3 门课，错密码只能打一次上游');
    } finally {
        CourseOrder.find = originalFind;
        CourseOrder.updateMany = originalUpdateMany;
        CourseOrder.findOneAndUpdate = originalOrderUpdate;
        CourseCategory.findById = originalCategoryFind;
        mxPlatform.submitOrder = originalSubmit;
    }
});

test('同一账号的待提交订单串行执行，不会被并发打上游', async () => {
    const originalFind = CourseOrder.find;
    const originalUpdateMany = CourseOrder.updateMany;
    const originalOrderUpdate = CourseOrder.findOneAndUpdate;
    const originalCategoryFind = CourseCategory.findById;
    const originalSubmit = mxPlatform.submitOrder;

    const candidates = [
        { _id: 'a1', account: 'a' },
        { _id: 'a2', account: 'a' },
        { _id: 'b1', account: 'b' }
    ];
    const base = {
        batchId: 'batch-1',
        categoryId: 'category-1',
        school: 'School',
        password: encrypt('password'),
        courseId: 'course-1',
        courseName: 'Course',
        duration: 30
    };
    const orders = {
        a1: { _id: 'a1', tradeNo: 'WK-a1', account: 'a', ...base },
        a2: { _id: 'a2', tradeNo: 'WK-a2', account: 'a', ...base },
        b1: { _id: 'b1', tradeNo: 'WK-b1', account: 'b', ...base }
    };

    CourseOrder.find = stubFind(candidates);
    CourseOrder.updateMany = async () => ({ modifiedCount: 0 });
    CourseOrder.findOneAndUpdate = async (filter) => {
        if (filter.status === 'Submitting') return {};
        return orders[filter._id] || null;
    };
    CourseCategory.findById = async () => ({ noun: 'platform-1', docking: 'mx' });

    let activeForA = 0;
    let maxActiveForA = 0;
    const submitted = [];
    mxPlatform.submitOrder = async ({ user }) => {
        submitted.push(user);
        if (user === 'a') {
            activeForA += 1;
            maxActiveForA = Math.max(maxActiveForA, activeForA);
            await new Promise((resolve) => setTimeout(resolve, 5));
            activeForA -= 1;
        }
        return { code: 0, id: `${user}-ok` };
    };

    try {
        const processed = await worker.drainOnce();
        assert.equal(processed, 3);
        assert.equal(maxActiveForA, 1, '同一账号的两次提交不能并发');
        assert.deepEqual(submitted.filter((user) => user === 'a'), ['a', 'a']);
        assert.deepEqual(submitted.filter((user) => user === 'b'), ['b']);
    } finally {
        CourseOrder.find = originalFind;
        CourseOrder.updateMany = originalUpdateMany;
        CourseOrder.findOneAndUpdate = originalOrderUpdate;
        CourseCategory.findById = originalCategoryFind;
        mxPlatform.submitOrder = originalSubmit;
    }
});

test('查课被上游拒绝后，同一组凭据在冷却期内不再打上游，换密码可以立刻重试', async () => {
    const originalCategoryFind = CourseCategory.findById;
    const originalQuery = mxPlatform.queryCourses;
    let queries = 0;

    CourseCategory.findById = async () => ({
        _id: 'category-1', getnoun: '10', queryplat: 'mx', docking: 'mx'
    });
    mxPlatform.queryCourses = async () => {
        queries += 1;
        throw credentialError('账号或密码错误');
    };

    const body = { categoryId: 'category-1', user: 'account', pass: 'wrong', school: 'School' };

    try {
        const first = responseRecorder();
        await courseOrderController.queryCourseList(requestFor(body), first);
        assert.equal(first.statusCode, 400);
        assert.equal(first.body.code, 'UPSTREAM_CREDENTIAL_REJECTED');
        assert.equal(queries, 1);

        const second = responseRecorder();
        await courseOrderController.queryCourseList(requestFor(body), second);
        assert.equal(second.statusCode, 429);
        assert.equal(second.body.code, 'UPSTREAM_CREDENTIAL_COOLDOWN');
        assert.equal(queries, 1, '冷却期内不得再次请求上游');
        assert.ok(second.body.retryAfter > 0);

        // 改密码等于换了一组凭据，必须允许用户立刻验证，而不是干等冷却结束。
        const third = responseRecorder();
        await courseOrderController.queryCourseList(
            requestFor({ ...body, pass: 'new-password' }),
            third
        );
        assert.equal(third.statusCode, 400);
        assert.equal(queries, 2);
    } finally {
        CourseCategory.findById = originalCategoryFind;
        mxPlatform.queryCourses = originalQuery;
    }
});

test('同一账号连续换错密码会被账号层锁住，不再无限试', async () => {
    const originalCategoryFind = CourseCategory.findById;
    const originalQuery = mxPlatform.queryCourses;
    let queries = 0;

    CourseCategory.findById = async () => ({
        _id: 'category-1', getnoun: '10', queryplat: 'mx', docking: 'mx'
    });
    mxPlatform.queryCourses = async () => {
        queries += 1;
        throw credentialError('账号或密码错误');
    };

    try {
        for (const pass of ['wrong-1', 'wrong-2', 'wrong-3']) {
            const response = responseRecorder();
            await courseOrderController.queryCourseList(
                requestFor({ categoryId: 'category-1', user: 'account', pass, school: 'School' }),
                response
            );
            assert.equal(response.statusCode, 400, `第 ${pass} 次应当打到上游`);
        }
        assert.equal(queries, 3);

        // 第四次换新密码也被账号层拦住，最多 3 次失败登录。
        const blocked = responseRecorder();
        await courseOrderController.queryCourseList(
            requestFor({ categoryId: 'category-1', user: 'account', pass: 'wrong-4', school: 'School' }),
            blocked
        );
        assert.equal(blocked.statusCode, 429);
        assert.equal(blocked.body.code, 'UPSTREAM_CREDENTIAL_COOLDOWN');
        assert.equal(queries, 3, '账号层锁住后不得再请求上游');
    } finally {
        CourseCategory.findById = originalCategoryFind;
        mxPlatform.queryCourses = originalQuery;
    }
});
