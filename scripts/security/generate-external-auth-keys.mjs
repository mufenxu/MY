import crypto from 'node:crypto';

const { privateKey, publicKey } = crypto.generateKeyPairSync('ed25519');
const stamp = new Date().toISOString().slice(0, 10).replace(/-/g, '');

console.log(`PLATFORM_EXTERNAL_AUTH_PRIVATE_KEY=${privateKey.export({ format: 'der', type: 'pkcs8' }).toString('base64url')}`);
console.log(`PLATFORM_EXTERNAL_AUTH_PUBLIC_KEY=${publicKey.export({ format: 'der', type: 'spki' }).toString('base64url')}`);
console.log(`PLATFORM_EXTERNAL_AUTH_KEY_ID=external-auth-${stamp}`);
