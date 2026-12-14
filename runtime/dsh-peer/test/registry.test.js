import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Context } from '@deepseek-ai/cordis';
import SystemPrompt from '@deepseek-ai/dsh-system-prompt';
import ToolRuntime, { defineTool } from '@deepseek-ai/dsh-tools';
import { createScope } from '@deepseek-ai/dsh-scope';
import { apply } from '../index.js';
import { executePeerTool, peerToolSchemas } from '../tools-compat.js';

test('real Harness registry accepts plugin schemas, scoped tools, result rendering and permission guards', async () => {
  const ctx = new Context();
  new SystemPrompt(ctx, {}); new ToolRuntime(ctx);
  if (ctx.tools.setRoot) (await import('@deepseek-ai/dsh-tool-registry-native')).apply(ctx);
  const agent = { id: 'registry-test' };
  const scope = createScope(ctx, agent);
  ctx.agents = { get: id => id === agent.id ? agent : undefined };
  apply(ctx);
  let invoked = false;
  scope.ctx.tools.register(defineTool({ name: 'local_test', description: 'test scoped native tool', parameters: {},
    output: { schema: { type: 'string' }, render: (_args, value) => [{ type: 'text', text: value }] },
    async execute() { invoked = true; return 'done'; },
  }));
  assert.equal(peerToolSchemas(ctx.tools).some(item => item.name === 'local_test'), false);
  assert.equal(peerToolSchemas(ctx.tools, agent).some(item => item.name === 'local_test'), true);
  assert.equal((ctx.tools.getAll?.(agent) ?? ctx.tools.schemas(agent)).filter(item => item.name.startsWith('peer_')).length, 6);
  const signal = new AbortController().signal;
  const status = await executePeerTool(ctx.tools, { callId: 'status', name: 'peer_status', arguments: {}, agent, signal });
  assert.equal(status.isError, false); assert.match(status.content[0].text, /disconnected/);
  const removeGuard = ctx.tools.guard(exec => exec.name === 'local_test' ? 'permission denied' : undefined);
  const denied = await executePeerTool(ctx.tools, { callId: 'denied', name: 'local_test', arguments: {}, agent, signal });
  assert.equal(denied.isError, true); assert.equal(invoked, false);
  removeGuard();
  const result = await executePeerTool(ctx.tools, { callId: 'allowed', name: 'local_test', arguments: {}, agent, signal });
  assert.equal(result.isError, false); assert.equal(result.content[0].text, 'done');
  const stop = await executePeerTool(ctx.tools, { callId: 'stop', name: 'peer_disconnect', arguments: {}, agent, signal });
  assert.equal(stop.isError, false);
  await scope.dispose();
});

test('0.2 batch execution sends only admitted schemas and preserves argument and result identity', async () => {
  const agent = {}, signal = new AbortController().signal;
  const result = { isError: false, content: [{ type: 'text', text: 'ok' }] };
  const tools = {
    setExecutor() {},
    schemas: () => ['read', 'hidden', 'run_code', 'peer_call'].map(name => ({ name, description: name, parameters: {}, internal: true })),
    executable: name => name === 'hidden' ? undefined : { name },
    async execute(input) {
      assert.equal(input.agent, agent);
      assert.equal(input.signal, signal);
      assert.deepEqual(input.calls, [{ type: 'tool-call', id: 'id', name: 'read', arguments: '{"path":"测试"}' }]);
      return { results: [{ callId: 'id', result }] };
    },
  };
  assert.deepEqual(peerToolSchemas(tools, agent), [{ name: 'read', description: 'read', parameters: {} }]);
  assert.equal(await executePeerTool(tools, { agent, signal, callId: 'id', name: 'read', arguments: { path: '测试' } }), result);
});

test('unknown or mismatched batch outcomes never cause a second execution', async () => {
  let calls = 0;
  const input = { name: 'operation', callId: 'id', signal: new AbortController().signal };
  const tools = {
    setRoot() {}, getAll: () => [],
    async execute() {
      calls++;
      return { results: [{ callId: 'other', result: { isError: false, content: [] } }] };
    },
  };
  await assert.rejects(executePeerTool(tools, input), /不要自动重试/);
  await assert.rejects(executePeerTool({ execute: tools.execute }, input), /不兼容/);
  await assert.rejects(executePeerTool(tools, { ...input, signal: AbortSignal.abort() }), { name: 'AbortError' });
  assert.equal(calls, 1);
});
