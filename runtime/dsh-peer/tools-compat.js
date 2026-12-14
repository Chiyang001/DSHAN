// Select the calling convention before dispatch. Never retry a failed batch as
// a single call: the remote operation may already have changed the device.
function toolApi(tools) {
  if (typeof tools?.execute === 'function') {
    if (typeof tools.getAll === 'function' && typeof tools.setRoot === 'function') return 'registry';
    if (typeof tools.schemas === 'function') return typeof tools.setExecutor === 'function' ? 'batch' : 'single';
  }
  throw Error('当前 DSH 内核的工具接口不兼容，请更新连接插件。');
}

export function peerToolSchemas(tools, agent) {
  const api = toolApi(tools);
  const entries = api === 'registry' ? tools.getAll(agent) : tools.schemas(agent);
  return entries.filter(({ name }) => {
    if (name.startsWith('peer_') || name === 'run_code') return false;
    if (api === 'registry') return true; // Only directly callable entries of this scope's root.
    if (typeof tools.executable === 'function') return !!tools.executable(name, agent);
    return typeof tools.resolveExecution !== 'function' || !!tools.resolveExecution(name, agent, false);
  }).map(({ name, description, parameters }) => ({ name, description, parameters }));
}

export async function executePeerTool(tools, input) {
  const api = toolApi(tools);
  const { callId, name, agent, signal } = input;
  signal.throwIfAborted();
  let result;
  if (api === 'single') {
    result = await tools.execute(input);
  } else {
    const args = JSON.stringify(input.arguments === undefined ? {} : input.arguments);
    if (args === undefined) throw Error('联动工具参数必须可序列化为 JSON。');
    const batch = await tools.execute({
      calls: [{ type: 'tool-call', id: callId, name, arguments: args }], agent, signal,
    });
    if (Array.isArray(batch?.results) && batch.results.length === 1 && batch.results[0]?.callId === callId) {
      result = batch.results[0].result;
    }
  }
  if (!Array.isArray(result?.content) || typeof result.isError !== 'boolean') {
    throw Error('DSH 工具返回结果不匹配，操作可能已执行，请先核对结果，不要自动重试。');
  }
  return result;
}
