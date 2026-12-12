import { BridgeError } from './protocol.mjs';
import { validVisionInput } from './vision-input.mjs';
import {validTaskPlanSchema,taskPlanResultProblem} from './task-plan-contract.mjs';
import {validGuidanceV04Schema,validGuidanceV04Result} from './guidance-v04-contract.mjs';
import {validGuidanceV04CompactSchema,validGuidanceV04CompactResult} from './guidance-v04-compact-contract.mjs';
import {validGuidanceV04MotionSchema,validGuidanceV04MotionResult} from './guidance-v04-motion-contract.mjs';

const invalid = () => new BridgeError('invalid_model_request', '구독 요청의 모델과 형식을 확인해주세요.', 400);
export const PAID_GUIDANCE_MODEL = 'gpt-6.2-sol';
export const PAID_GUIDANCE_OUTPUT_LIMIT = 1024;
// A completed inference with an unusable V3 plan is a semantic rejection. Public proxies can replace 502 bodies.
const rejectedTaskPlan = code => new BridgeError(code, 'AI 안내 계획을 검증하지 못했습니다.', 422);
function validateRequest(value, models) {
  const allowed = new Set(['model', 'store', 'stream', 'service_tier', 'reasoning', 'instructions', 'input', 'text']);
  if (!value || Array.isArray(value) || Object.keys(value).some(k => !allowed.has(k)) ||
      !models.includes(value.model) || value.store !== false || value.stream !== true || value.service_tier !== 'default' ||
      value.reasoning?.effort !== 'low' || Object.keys(value.reasoning).length !== 1 ||
      typeof value.instructions !== 'string' || !value.instructions || value.instructions.length > 8000 ||
      !Array.isArray(value.input) || value.input.length !== 1 || value.input[0]?.role !== 'user' ||
      Object.keys(value.input[0]).some(k => !['role', 'content'].includes(k)) ||
      !(typeof value.input[0].content === 'string' && value.input[0].content.length <= 60_000 || validVisionInput(value.input))) throw invalid();
  const f = value.text?.format, schema = f?.schema;
  if (Object.keys(value.text ?? {}).length !== 1 || f?.type !== 'json_schema' || f.strict !== true ||
      !['screen_guidance', 'app_routing', 'task_plan', 'guidance_turn_v04','guidance_turn_v04_compact','guidance_turn_v04_motion'].includes(f.name) || Object.keys(f).some(k => !['type', 'strict', 'name', 'schema'].includes(k)) ||
      schema?.type !== 'object' || schema.additionalProperties !== false || !schema.properties || Array.isArray(schema.properties) ||
      Object.keys(schema).some(k => !['type', 'additionalProperties', 'properties', 'required'].includes(k))) throw invalid();
  if(['guidance_turn_v04','guidance_turn_v04_compact','guidance_turn_v04_motion'].includes(f.name)) {
    if(!(f.name==='guidance_turn_v04_motion'?validGuidanceV04MotionSchema(schema):f.name==='guidance_turn_v04'?validGuidanceV04Schema(schema):validGuidanceV04CompactSchema(schema))) throw invalid();
    const text = typeof value.input[0].content === 'string' ? value.input[0].content : value.input[0].content[0].text;
    let context;
    try { context = JSON.parse(text); } catch { throw invalid(); }
    if(context?.protocol !== 'chanchanhi/0.4' || typeof context.goal !== 'string' || !context.goal.trim() ||
        !Number.isSafeInteger(context.screen?.snapshotId) || !Array.isArray(context.screen?.nodes) || !Array.isArray(context.history)) throw invalid();
    return structuredClone(value);
  }
  if(f.name==='task_plan'){
    if(typeof value.input[0].content!=='string'||!validTaskPlanSchema(schema))throw invalid();
    return structuredClone(value);
  }
  const names = Object.keys(schema.properties);
  if (!names.length || names.length > 200 || !Array.isArray(schema.required) ||
      new Set(schema.required).size !== names.length || schema.required.length !== names.length ||
      names.some(name => !schema.required.includes(name) || !/^(?:choice|message|evidenceNodeIds|route|app_\d+)$/.test(name))) throw invalid();
  for (const [name, field] of Object.entries(schema.properties)) {
    if (name === 'evidenceNodeIds') {
      if (f.name !== 'screen_guidance' || field?.type !== 'array' || field.maxItems !== 3 ||
          Object.keys(field).some(k => !['type', 'maxItems', 'items'].includes(k)) ||
          field.items?.type !== 'integer' || Object.keys(field.items).length !== 1) throw invalid();
      continue;
    }
    if (field?.type !== 'string' || Object.keys(field).some(k => !['type', 'enum'].includes(k))) throw invalid();
    if (name === 'message') { if (field.enum !== undefined) throw invalid(); }
    else if (!Array.isArray(field.enum) || !field.enum.length || field.enum.length > 200 ||
      field.enum.some(v => typeof v !== 'string' || !/^[a-z][a-z0-9_]{0,100}$/.test(v)) || new Set(field.enum).size !== field.enum.length) throw invalid();
  }
  if (f.name === 'screen_guidance' && (![2, 3].includes(names.length) || !names.includes('choice') ||
      !names.includes('message') || (names.length === 3 && !names.includes('evidenceNodeIds')))) throw invalid();
  if (Array.isArray(value.input[0].content) && f.name !== 'screen_guidance') throw invalid();
  return structuredClone(value);
}

export function validateModelRequest(value) {
  return validateRequest(value, ['gpt-6.1-sol','gpt-6.1-terra']);
}

export function validatePaidGuidanceRequest(value) {
  if (value?.text?.format?.name !== 'guidance_turn_v04_motion') throw invalid();
  const request = validateRequest(value, [PAID_GUIDANCE_MODEL]);
  return { ...request, stream: false, max_output_tokens: PAID_GUIDANCE_OUTPUT_LIMIT };
}

export function modelResult(response, request) {
  const taskPlan = request.text.format.name === 'task_plan';
  const compact=request.text.format.name==='guidance_turn_v04_compact';
  const motion=request.text.format.name==='guidance_turn_v04_motion';
  const guidanceV04 = motion || compact || request.text.format.name === 'guidance_turn_v04';
  const model = response?.model;
  if (response?.status !== 'completed' || response.error || typeof model !== 'string' ||
      !(model === request.model || model.startsWith(`${request.model}-`))) {
    if (guidanceV04) throw new BridgeError('guidance_v04_metadata', '0.4 응답의 완료 상태와 모델을 확인하지 못했습니다.', 422);
    throw new BridgeError('invalid_model_result', '구독 응답의 모델을 확인하지 못했습니다.', 502);
  }
  const parts = (response.output ?? []).filter(row => row.type === 'message').flatMap(row => row.content ?? []);
  const texts = parts.filter(p => p.type === 'output_text');
  if (parts.some(p => p.type === 'refusal') || texts.length !== 1 || typeof texts[0].text !== 'string' || texts[0].text.length > 16_384) {
    if (guidanceV04) throw new BridgeError('guidance_v04_content', '0.4 응답의 단일 도구 내용을 확인하지 못했습니다.', 422);
    throw new BridgeError('invalid_model_result', '구독 응답 형식을 확인하지 못했습니다.', 502);
  }
  let data;
  try { data = JSON.parse(texts[0].text); } catch {
    if (guidanceV04) throw new BridgeError('guidance_v04_json', '0.4 응답이 올바른 JSON이 아닙니다.', 422);
    if (taskPlan) throw rejectedTaskPlan('task_plan_json');
    throw new BridgeError('invalid_model_result', '구독 안내가 올바른 JSON이 아닙니다.', 502);
  }
  const schema = request.text.format.schema;
  const validField = k => k === 'evidenceNodeIds'
    ? Array.isArray(data[k]) && data[k].length <= 3 &&
      data[k].every(id => Number.isSafeInteger(id) && id >= 0 && id <= 2_147_483_647) &&
      new Set(data[k]).size === data[k].length
    : typeof data[k] === 'string' && (!schema.properties[k].enum || schema.properties[k].enum.includes(data[k])) &&
      (k !== 'message' || data[k].length <= 240);
  if (guidanceV04) {
    if (!(motion?validGuidanceV04MotionResult(data):compact?validGuidanceV04CompactResult(data):validGuidanceV04Result(data))) throw new BridgeError('invalid_guidance_v04_result', '0.4 도구 요청 형식을 확인하지 못했습니다.', 422);
  } else if (taskPlan) {
    const problem = taskPlanResultProblem(data, request);
    if (problem === 'task_plan_context') throw invalid();
    if (problem) throw rejectedTaskPlan(problem);
  } else if (!data || Array.isArray(data) || Object.keys(data).length !== schema.required.length ||
      !schema.required.every(k => Object.hasOwn(data,k) && validField(k))) {
    throw new BridgeError('invalid_model_result', '구독 안내의 선택값을 확인하지 못했습니다.', 502);
  }
  if (request.text.format.name === 'screen_guidance' && schema.properties.evidenceNodeIds) {
    let input;
    try {
      const content = request.input[0].content;
      input = JSON.parse(typeof content === 'string' ? content : content.find(p => p.type === 'input_text')?.text);
    } catch { /* Missing screen evidence must never authorize arrival. */ }
    const nodeIds = new Set((Array.isArray(input?.nodes) ? input.nodes : []).map(node => node.id));
    if (data.choice === 'confirm' ? !data.evidenceNodeIds.length || data.evidenceNodeIds.some(id => !nodeIds.has(id))
        : data.evidenceNodeIds.length !== 0)
      throw new BridgeError('invalid_model_result', '도착 판단의 화면 근거를 확인하지 못했습니다.', 502);
  }
  for (const key of ['input_tokens', 'output_tokens']) {
    if (!Number.isSafeInteger(response.usage?.[key]) || response.usage[key] < 0 || response.usage[key] > 1_000_000)
      throw new BridgeError('invalid_model_usage', '구독 사용량을 확인하지 못했습니다.', 502);
  }
  return { status: 'completed', model, output: [{ type: 'message', content: [{ type: 'output_text', text: JSON.stringify(data) }] }],
    usage: { input_tokens: response.usage.input_tokens, output_tokens: response.usage.output_tokens }, billingMode: 'chatgpt_subscription' };
}
