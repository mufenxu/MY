import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildChatCompletionsUrl,
  parseAssistantReply,
  runAssistantChat,
} from '../src/ai-assistant.mjs';

const baseConfig = {
  apiBaseUrl: 'https://sub2api.example.com',
  apiKey: 'test-key',
  model: 'gpt-6-luna',
  timeoutMs: 5_000,
  maxTokens: 200,
};

function jsonResponse(payload, status = 200) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

test('buildChatCompletionsUrl accepts gateway root, /v1 and full endpoint', () => {
  assert.equal(buildChatCompletionsUrl('https://gw.example.com/'), 'https://gw.example.com/v1/chat/completions');
  assert.equal(buildChatCompletionsUrl('https://gw.example.com/v1'), 'https://gw.example.com/v1/chat/completions');
  assert.equal(buildChatCompletionsUrl('https://gw.example.com/v1/chat/completions'), 'https://gw.example.com/v1/chat/completions');
});

test('assistant accepts delete_todo action and forwards answer style', async () => {
  let requestBody = null;
  const result = await runAssistantChat({
    config: baseConfig,
    messages: [{ role: 'user', content: '删除交实验报告这个待办' }],
    context: { snapshot: { pendingTodoCount: 1 } },
    style: 'concise',
    fetchImpl: async (_url, options) => {
      requestBody = JSON.parse(options.body);
      return jsonResponse({
        choices: [{
          message: {
            content: JSON.stringify({
              reply: '确认后将删除该待办。',
              actions: [{ type: 'delete_todo', title: '交实验报告' }],
            }),
          },
        }],
      });
    },
  });

  assert.equal(requestBody.model, 'gpt-6-luna');
  assert.match(requestBody.messages[0].content, /简洁/);
  assert.match(requestBody.messages[0].content, /delete_todo/);
  assert.deepEqual(result.actions, [{ type: 'delete_todo', title: '交实验报告' }]);
});

test('assistant maps upstream 404 to a specific model error and logs details', async () => {
  const warnings = [];
  const originalWarn = console.warn;
  console.warn = (...args) => warnings.push(args);
  try {
    await assert.rejects(
      () => runAssistantChat({
        config: baseConfig,
        messages: [{ role: 'user', content: '你好' }],
        fetchImpl: async () => jsonResponse({ error: { message: 'model not found' } }, 404),
      }),
      (error) => error.code === 'AI_MODEL_NOT_FOUND' && error.status === 502,
    );
  } finally {
    console.warn = originalWarn;
  }
  assert.equal(warnings.length, 1);
  assert.match(JSON.stringify(warnings[0]), /model not found/);
});

test('parseAssistantReply keeps only supported actions', () => {
  const reply = parseAssistantReply(JSON.stringify({
    reply: '好的',
    actions: [
      { type: 'delete_todo', title: '旧待办' },
      { type: 'drop_database', title: '危险操作' },
    ],
  }));
  assert.deepEqual(reply.actions, [{ type: 'delete_todo', title: '旧待办' }]);
});
