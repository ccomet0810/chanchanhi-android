import {readFileSync} from 'node:fs';

// One canonical contract is packaged in Android and read here. No V3 schema translation.
export const guidanceV04Schema = JSON.parse(readFileSync(new URL('./guidance-v04.schema.json', import.meta.url), 'utf8'));
const canonical = value => Array.isArray(value) ? value.map(canonical) :
  value && typeof value === 'object' ? Object.fromEntries(Object.keys(value).sort().map(k=>[k,canonical(value[k])])) : value;
export const validGuidanceV04Schema = value => JSON.stringify(canonical(value)) === JSON.stringify(canonical(guidanceV04Schema));

export function matches(value, schema) {
  if(schema.anyOf)return schema.anyOf.some(branch=>matches(value,branch));
  const types = Array.isArray(schema.type) ? schema.type : [schema.type];
  const type = value === null ? 'null' : Array.isArray(value) ? 'array' : Number.isSafeInteger(value) ? 'integer' : typeof value;
  if (!types.includes(type) || schema.enum && !schema.enum.includes(value)) return false;
  if (type === 'string' && (value.length < (schema.minLength ?? 0) || value.length > (schema.maxLength ?? Infinity))) return false;
  if (type === 'array' && (value.length < (schema.minItems ?? 0) || value.length > (schema.maxItems ?? Infinity) || value.some(v=>!matches(v,schema.items)))) return false;
  if (type === 'object' && (Object.keys(value).length !== schema.required.length ||
      Object.keys(value).some(k=>!schema.required.includes(k)) || schema.required.some(k=>!Object.hasOwn(value,k)||!matches(value[k],schema.properties[k])))) return false;
  return true;
}
export function validGuidanceV04Result(value) {
  if (!matches(value,guidanceV04Schema)) return false;
  const needsScreen = ['guide','finish'].includes(value.name);
  if (needsScreen && (!Number.isSafeInteger(value.snapshotId) || value.snapshotId < 1)) return false;
  if (value.name === 'guide' && (!value.instruction?.trim() || !value.action || !value.expectedChange?.trim())) return false;
  if (value.name === 'ask_user' && !value.question?.trim()) return false;
  if (value.name === 'open_app' && !/^[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+$/.test(value.packageName ?? '')) return false;
  if (value.name === 'update_plan' && (!value.plan.length || value.plan.filter(s=>s.status === 'in_progress').length > 1)) return false;
  if (value.name === 'finish' && !value.evidenceNodeIds.length && !value.region) return false;
  return true;
}
