const test = require('node:test');
const assert = require('node:assert/strict');

process.env.CORE_JWT_SECRET = process.env.CORE_JWT_SECRET || 'test-only-core-jwt-secret-0123456789';
process.env.MONGODB_URI = process.env.MONGODB_URI || 'mongodb://127.0.0.1:27017/core_app_test';

const scanController = require('../controllers/authScanController');

function createResponse() {
    return {
        statusCode: 200,
        body: null,
        headers: {},
        status(code) {
            this.statusCode = code;
            return this;
        },
        json(payload) {
            this.body = payload;
            return this;
        },
        setHeader(name, value) {
            this.headers[name] = value;
        },
    };
}

test('confirmed scan login returns a temp auth code instead of expiring immediately', async () => {
    const created = createResponse();
    await scanController.createQRCode({ body: { appId: 'admin-dashboard' } }, created);
    assert.ok(created.body.qrToken, 'create should return a qrToken');
    assert.ok(created.body.pollToken, 'create should return a separate pollToken');
    assert.notEqual(created.body.qrToken, created.body.pollToken);

    const scanned = createResponse();
    await scanController.scanQRCode(
        { body: { qrToken: created.body.qrToken }, user: { id: 'admin-1' } },
        scanned,
    );
    assert.equal(scanned.body.success, true);

    const confirmed = createResponse();
    await scanController.confirmLogin(
        { body: { qrToken: created.body.qrToken }, user: { id: 'admin-1' } },
        confirmed,
    );
    assert.equal(confirmed.body.success, true);

    const polled = createResponse();
    await scanController.checkStatus({ query: { pollToken: created.body.pollToken } }, polled);
    assert.equal(polled.body.status, 'confirmed');
    assert.match(polled.body.tempAuthCode, /^[0-9a-f]{32}$/);
});

test('polling with the qrToken alone is rejected so a photographed code cannot steal the exchange code', async () => {
    const created = createResponse();
    await scanController.createQRCode({ body: { appId: 'admin-dashboard' } }, created);

    const polledWithQrToken = createResponse();
    await scanController.checkStatus({ query: { qrToken: created.body.qrToken } }, polledWithQrToken);
    assert.equal(polledWithQrToken.statusCode, 400);

    const polledWithNothing = createResponse();
    await scanController.checkStatus({ query: {} }, polledWithNothing);
    assert.equal(polledWithNothing.statusCode, 400);
});

test('confirm requires the scanning user to own the session', async () => {
    const created = createResponse();
    await scanController.createQRCode({ body: { appId: 'admin-dashboard' } }, created);

    await scanController.scanQRCode(
        { body: { qrToken: created.body.qrToken }, user: { id: 'admin-1' } },
        createResponse(),
    );

    const hijacked = createResponse();
    await scanController.confirmLogin(
        { body: { qrToken: created.body.qrToken }, user: { id: 'admin-2' } },
        hijacked,
    );
    assert.equal(hijacked.body.success, false);
});
